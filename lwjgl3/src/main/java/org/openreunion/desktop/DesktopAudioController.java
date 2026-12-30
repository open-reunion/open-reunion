package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.AudioDevice;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AdlibTrackAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.GroundWarSfxAsset;
import org.openreunion.media.asset.ModuleMusicAsset;
import org.openreunion.media.asset.MusicAsset;
import org.openreunion.media.asset.SfxAsset;
import org.openreunion.media.asset.SoundtrackModuleAsset;
import org.openreunion.media.asset.SpaceWarSfxAsset;
import org.openreunion.media.asset.UiSfxAsset;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.MusicDspProcessor;
import org.openreunion.media.presentation.PreparedSfxClip;
import org.openreunion.media.presentation.StreamingMusicTrack;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * Pure-Java desktop stereo audio engine streaming ProTracker modules or AdLib OPL2 FM tunes and mixing resampled
 * {@code .SMP} sound effects through a single libGDX {@link AudioDevice}.
 *
 * <p>Recoverable audio-device initialisation or write failures mute hardware output cleanly without altering campaign
 * gameplay state, while invalid decoded media propagates verification exceptions normally.
 */
final class DesktopAudioController implements AutoCloseable {
    static final int SAMPLE_RATE_HZ = 44_100;
    static final int CHUNK_FRAMES = 1024;
    static final String ENTRY_MENU_TRACK_KEY = "choise";
    static final String ENTRY_MENU_MUSIC_PATH = SoundtrackModuleAsset.CHOISE.canonicalRelativePath();
    static final int HERO_VOICE_SAMPLE_NUMBER = 6;
    private static final Logger LOG = LoggerFactory.getLogger(DesktopAudioController.class);

    @FunctionalInterface
    interface AudioDeviceFactory {
        AudioDevice create(int sampleRateHz, boolean isMono);
    }

    enum VoiceKind {
        REGULAR,
        TYPEWRITER,
        AMBIENT,
        HERO_SELECT
    }

    private static final class ActiveSfxVoice {
        final VoiceKind kind;
        final short[] stereoPcm;
        int sampleOffset;

        ActiveSfxVoice(VoiceKind kind, short[] stereoPcm) {
            this.kind = kind;
            this.stereoPcm = stereoPcm;
        }
    }

    private record CachedResampledSfx(PreparedSfxClip sourceClip, short[] stereoPcm) {}

    record CutsceneMusicPosition(int order, int row, boolean ended) {}

    private final MediaRoleRepository mediaRoles;
    private final AudioDeviceFactory deviceFactory;
    private final boolean customDeviceFactory;
    private final boolean synchronousMixingMode;
    private final ReentrantLock stateLock = new ReentrantLock(true);
    private final List<ActiveSfxVoice> activeVoices = new ArrayList<>();
    private final List<String> playedSfxLogForTesting = new ArrayList<>();
    private final Map<String, CachedResampledSfx> resampledSfxCache = new HashMap<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final MusicDspProcessor musicDsp = new MusicDspProcessor(SAMPLE_RATE_HZ);
    private final SplittableRandom ambientRandom = new SplittableRandom();

    private AdmittedMediaSet cachedBinding;
    private AudioDevice device;
    private int lastPubAmbientIndex;
    private boolean deviceAttempted;
    private boolean backendEnabled = true;
    private AudioPreferences preferences = AudioPreferences.DEFAULTS;
    private boolean soundFxEnabled = true;
    private int requestedTrack;
    private MusicFormat activeMusicFormat = MusicFormat.MOD;
    private String activeTrackKey = "";
    private String activeMusicPath = "";
    private boolean heroVoiceHeld;
    private StreamingMusicTrack musicTrack;
    private StreamingMusicTrack cutsceneTrack;
    private float cutsceneFadeGain = 1.0f;
    private double cutsceneClockRemainder;
    private short[] scratchMusicBuf = new short[CHUNK_FRAMES * 2];
    private Thread audioThread;
    private boolean disposed;

    DesktopAudioController(MediaRoleRepository mediaRoles) {
        this(mediaRoles, defaultDeviceFactory(), false, false);
    }

    DesktopAudioController(MediaRoleRepository mediaRoles, AudioDeviceFactory deviceFactory) {
        this(mediaRoles, deviceFactory, true, false);
    }

    /** Creates an in-memory mixer controller for deterministic {@link #mixNextChunkForTesting} unit tests. */
    static DesktopAudioController forSynchronousMixingTest(MediaRoleRepository mediaRoles) {
        return new DesktopAudioController(
                mediaRoles,
                (_, _) -> {
                    throw new IllegalStateException("Synchronous mixing test mode");
                },
                false,
                true);
    }

    private DesktopAudioController(
            MediaRoleRepository mediaRoles,
            AudioDeviceFactory deviceFactory,
            boolean customDeviceFactory,
            boolean synchronousMixingMode) {
        this.mediaRoles = Objects.requireNonNull(mediaRoles, "mediaRoles");
        this.deviceFactory = Objects.requireNonNull(deviceFactory, "deviceFactory");
        this.customDeviceFactory = customDeviceFactory;
        this.synchronousMixingMode = synchronousMixingMode;
        this.musicDsp.setEnabled(this.preferences.musicDspEnabled());
        if (synchronousMixingMode) {
            this.deviceAttempted = true;
            this.backendEnabled = false;
        }
    }

    private static AudioDeviceFactory defaultDeviceFactory() {
        return (sampleRateHz, isMono) -> {
            if (Boolean.getBoolean("openreunion.disableAudio") || Gdx.audio == null) {
                throw new IllegalStateException("Audio output disabled or unavailable");
            }
            return Gdx.audio.newAudioDevice(sampleRateHz, isMono);
        };
    }

    static Optional<MusicAsset> resolveTrackAsset(String trackKey, MusicFormat format) {
        Objects.requireNonNull(trackKey, "trackKey");
        Objects.requireNonNull(format, "format");
        String normalised = normaliseTrackKey(trackKey);
        if ("endseq".equals(normalised)) {
            return Optional.of(CutsceneMusicAsset.VICTORY_ENDSEQ);
        }
        return switch (format) {
            case FM -> AdlibTrackAsset.fromTrackKey(normalised).map(asset -> asset);
            case MOD -> SoundtrackModuleAsset.fromTrackKey(normalised).map(asset -> asset);
        };
    }

    static String normaliseTrackKey(String pathOrKey) {
        Objects.requireNonNull(pathOrKey, "pathOrKey");
        String trimmed = pathOrKey.trim().toUpperCase(Locale.ROOT);
        if (trimmed.startsWith("ANIM/")) {
            trimmed = trimmed.substring("ANIM/".length());
        } else if (trimmed.startsWith("GRWAR/")) {
            trimmed = trimmed.substring("GRWAR/".length());
        } else if (trimmed.startsWith("VICTORY/")) {
            trimmed = trimmed.substring("VICTORY/".length());
        }
        if (trimmed.endsWith(".SPD") || trimmed.endsWith(".PIC") || trimmed.endsWith(".MOD")) {
            trimmed = trimmed.substring(0, trimmed.length() - 4);
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** Applies updated user volume, mute, track, format, and music DSP preferences immediately. */
    void applyPreferences(AudioPreferences prefs) {
        Objects.requireNonNull(prefs, "prefs");
        stateLock.lock();
        try {
            boolean wasMuted = this.preferences.muted();
            this.preferences = prefs;
            boolean dspEnabled = prefs.musicDspEnabled();
            musicDsp.setEnabled(dspEnabled);
            musicDsp.setProfile(toDspProfile(activeMusicFormat));
            if (musicTrack != null) {
                musicTrack.setDspEnhanced(dspEnabled);
            }
            if ((!dspEnabled && (musicTrack == null || musicTrack.isStopped() || prefs.muted()))
                    || (!wasMuted && prefs.muted())) {
                musicDsp.resetDelayLines();
            }
            if (!wasMuted && prefs.muted()) {
                activeVoices.clear();
            }
        } finally {
            stateLock.unlock();
        }
    }

    boolean isMusicDspEnabled() {
        stateLock.lock();
        try {
            return preferences.musicDspEnabled();
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Toggles source resampling and post-mix stereo DSP for background music immediately without restarting playback or
     * altering SFX voices.
     */
    boolean setMusicDspEnabled(boolean enabled) {
        stateLock.lock();
        try {
            if (disposed) {
                return false;
            }
            this.preferences = this.preferences.withMusicDspEnabled(enabled);
            musicDsp.setEnabled(enabled);
            musicDsp.setProfile(toDspProfile(activeMusicFormat));
            if (musicTrack != null) {
                musicTrack.setDspEnhanced(enabled);
            }
            if (!enabled && (musicTrack == null || musicTrack.isStopped() || this.preferences.muted())) {
                musicDsp.resetDelayLines();
            }
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    AudioPreferences preferences() {
        stateLock.lock();
        try {
            return preferences;
        } finally {
            stateLock.unlock();
        }
    }

    /** Returns {@code true} when live audio hardware backend is available and has not faulted or been disabled. */
    boolean isBackendEnabled() {
        stateLock.lock();
        try {
            return !disposed
                    && backendEnabled
                    && (customDeviceFactory || (!Boolean.getBoolean("openreunion.disableAudio") && Gdx.audio != null));
        } finally {
            stateLock.unlock();
        }
    }

    boolean isAudioLoopRunningForTesting() {
        return running.get();
    }

    boolean isSoundFxEnabled() {
        stateLock.lock();
        try {
            return soundFxEnabled;
        } finally {
            stateLock.unlock();
        }
    }

    void setSoundFxEnabled(boolean enabled) {
        stateLock.lock();
        try {
            this.soundFxEnabled = enabled;
        } finally {
            stateLock.unlock();
        }
    }

    int activeTrackNumber() {
        stateLock.lock();
        try {
            return requestedTrack;
        } finally {
            stateLock.unlock();
        }
    }

    MusicFormat activeMusicFormat() {
        stateLock.lock();
        try {
            return activeMusicFormat;
        } finally {
            stateLock.unlock();
        }
    }

    String activeTrackKey() {
        stateLock.lock();
        try {
            return activeTrackKey;
        } finally {
            stateLock.unlock();
        }
    }

    boolean isInteractionMusicActive() {
        stateLock.lock();
        try {
            return isInteractionTrackKey(activeTrackKey);
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Returns Disk {@code 12} lamp/tray track state: {@code 0} when stopped or playing entry menu music,
     * {@code 1}/{@code 2} for Disk music tracks, or {@code 3} when an interaction cue (such as {@code TALK}) is
     * actively playing.
     */
    int diskSyncTrackState() {
        stateLock.lock();
        try {
            if (musicTrack == null || musicTrack.isStopped() || ENTRY_MENU_TRACK_KEY.equals(activeTrackKey)) {
                return AudioPreferences.TRACK_STOPPED;
            }
            if (isInteractionTrackKey(activeTrackKey)) {
                return 3;
            }
            return requestedTrack;
        } finally {
            stateLock.unlock();
        }
    }

    String activeMusicPath() {
        stateLock.lock();
        try {
            return activeMusicPath;
        } finally {
            stateLock.unlock();
        }
    }

    boolean isHeroVoiceHeld() {
        stateLock.lock();
        try {
            return heroVoiceHeld;
        } finally {
            stateLock.unlock();
        }
    }

    boolean isPlayingMusic() {
        stateLock.lock();
        try {
            return musicTrack != null && !musicTrack.isStopped();
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Starts or updates the pre-campaign entry theme ({@code ANIM/CHOISE.SPD} or {@code GRWAR/CHOISE.PIC}). In MOD
     * mode, holds the hero-select voice sample muted while {@code holdHeroVoice} is {@code true} and restarts with the
     * sample unmuted when transitioning into Hero Selection.
     */
    boolean playEntryMenuMusic(AdmittedMediaSet mediaSet, boolean holdHeroVoice) {
        if (mediaSet == null || (!synchronousMixingMode && !isBackendEnabled())) {
            return false;
        }
        MusicFormat targetFormat;
        stateLock.lock();
        try {
            if (disposed) {
                return false;
            }
            targetFormat = preferences.musicFormat();
            if (ENTRY_MENU_TRACK_KEY.equals(activeTrackKey)
                    && activeMusicFormat == targetFormat
                    && musicTrack != null
                    && !musicTrack.isStopped()) {
                boolean dspEnabled = this.preferences.musicDspEnabled();
                musicTrack.setDspEnhanced(dspEnabled);
                musicDsp.setProfile(toDspProfile(targetFormat));
                musicDsp.setEnabled(dspEnabled);
                if (this.heroVoiceHeld != holdHeroVoice) {
                    if (targetFormat == MusicFormat.MOD) {
                        musicTrack.setSampleMuted(HERO_VOICE_SAMPLE_NUMBER, holdHeroVoice);
                        if (!holdHeroVoice) {
                            musicTrack.reset();
                        }
                    }
                    this.heroVoiceHeld = holdHeroVoice;
                }
                if (!synchronousMixingMode && !ensureAudioLoopLocked()) {
                    rollbackMusicLocked();
                    return false;
                }
                return true;
            }
        } finally {
            stateLock.unlock();
        }
        Optional<MusicAsset> assetOpt = resolveTrackAsset(ENTRY_MENU_TRACK_KEY, targetFormat);
        if (assetOpt.isEmpty() || mediaSet.findMember(assetOpt.get()).isEmpty()) {
            return false;
        }
        MusicAsset asset = assetOpt.get();
        String path = asset.canonicalRelativePath();
        StreamingMusicTrack nextTrack = openTrack(mediaSet, asset);
        nextTrack.setSampleMuted(HERO_VOICE_SAMPLE_NUMBER, holdHeroVoice);
        stateLock.lock();
        try {
            if (disposed) {
                nextTrack.stop();
                return false;
            }
            if (this.musicTrack != null) {
                this.musicTrack.stop();
            }
            this.requestedTrack = AudioPreferences.TRACK_STOPPED;
            this.activeMusicFormat = targetFormat;
            this.activeTrackKey = ENTRY_MENU_TRACK_KEY;
            this.activeMusicPath = path;
            this.heroVoiceHeld = holdHeroVoice;
            this.cutsceneTrack = null;
            this.cutsceneFadeGain = 1.0f;
            this.cutsceneClockRemainder = 0.0;
            configureLoadedTrackDspLocked(nextTrack, targetFormat);
            this.musicTrack = nextTrack;
            if (!synchronousMixingMode && !ensureAudioLoopLocked()) {
                rollbackMusicLocked();
                return false;
            }
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Loads and starts looping Disk soundtrack {@code 1} ({@code MAIN1}) or {@code 2} ({@code MAIN2}) in the preferred
     * {@link MusicFormat}, or stops music when {@code trackNumber == 0}.
     */
    boolean selectMusicTrack(AdmittedMediaSet mediaSet, int trackNumber) {
        if (trackNumber == AudioPreferences.TRACK_STOPPED) {
            stopMusic();
            return true;
        }
        if (mediaSet == null || (!synchronousMixingMode && !isBackendEnabled())) {
            return false;
        }
        MusicFormat targetFormat;
        stateLock.lock();
        try {
            if (disposed) {
                return false;
            }
            targetFormat = preferences.musicFormat();
        } finally {
            stateLock.unlock();
        }
        String trackKey = trackNumber == AudioPreferences.TRACK_TWO ? "main2" : "main1";
        Optional<MusicAsset> assetOpt = resolveTrackAsset(trackKey, targetFormat);
        if (assetOpt.isEmpty() || mediaSet.findMember(assetOpt.get()).isEmpty()) {
            return false;
        }
        MusicAsset asset = assetOpt.get();
        String path = asset.canonicalRelativePath();
        // Verify and decode strictly via MediaRoleRepository before starting playback so corrupt media faults normally.
        StreamingMusicTrack nextTrack = openTrack(mediaSet, asset);
        stateLock.lock();
        try {
            if (disposed) {
                nextTrack.stop();
                return false;
            }
            if (this.musicTrack != null) {
                this.musicTrack.stop();
            }
            this.requestedTrack =
                    trackNumber == AudioPreferences.TRACK_TWO ? AudioPreferences.TRACK_TWO : AudioPreferences.TRACK_ONE;
            this.activeMusicFormat = targetFormat;
            this.activeTrackKey = trackKey;
            this.activeMusicPath = path;
            this.heroVoiceHeld = false;
            this.cutsceneTrack = null;
            this.cutsceneFadeGain = 1.0f;
            this.cutsceneClockRemainder = 0.0;
            configureLoadedTrackDspLocked(nextTrack, targetFormat);
            this.musicTrack = nextTrack;
            if (!synchronousMixingMode && !ensureAudioLoopLocked()) {
                rollbackMusicLocked();
                return false;
            }
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Plays a non-looping ProTracker MOD cutscene cue for {@code modPath}, unconditionally verifying and decoding the
     * module even when muted, FM mode, stopped, or without an audio device so silent cue progression and media
     * verification work uniformly.
     */
    boolean playCutsceneMusic(AdmittedMediaSet mediaSet, ModuleMusicAsset modAsset) {
        Objects.requireNonNull(mediaSet, "mediaSet");
        Objects.requireNonNull(modAsset, "modAsset");
        stateLock.lock();
        try {
            if (disposed) {
                return false;
            }
        } finally {
            stateLock.unlock();
        }
        StreamingMusicTrack nextTrack = mediaRoles.openMusicTrack(mediaSet, modAsset, SAMPLE_RATE_HZ);
        nextTrack.setLoopingEnabled(false);
        stateLock.lock();
        try {
            if (disposed) {
                nextTrack.stop();
                return false;
            }
            if (this.musicTrack != null) {
                this.musicTrack.stop();
            }
            this.requestedTrack = AudioPreferences.TRACK_STOPPED;
            this.activeMusicFormat = MusicFormat.MOD;
            this.activeTrackKey = "cutscene:" + modAsset.canonicalRelativePath();
            this.activeMusicPath = modAsset.canonicalRelativePath();
            this.heroVoiceHeld = false;
            this.cutsceneTrack = nextTrack;
            this.cutsceneFadeGain = 1.0f;
            this.cutsceneClockRemainder = 0.0;
            configureLoadedTrackDspLocked(nextTrack, MusicFormat.MOD);
            this.musicTrack = nextTrack;
            if (!synchronousMixingMode) {
                ensureAudioLoopLocked();
            }
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    /** Stops any active cutscene MOD track and resets cutscene fade gain cleanly. */
    void stopCutsceneMusic() {
        stateLock.lock();
        try {
            if (cutsceneTrack != null && cutsceneTrack == musicTrack) {
                rollbackMusicLocked();
                return;
            }
            if (cutsceneTrack != null) {
                cutsceneTrack.stop();
                cutsceneTrack = null;
            }
            cutsceneFadeGain = 1.0f;
            cutsceneClockRemainder = 0.0;
        } finally {
            stateLock.unlock();
        }
    }

    /** Applies linear cutscene fade gain ({@code 0.0f..1.0f}) without mutating user volume preferences. */
    void setCutsceneFadeGain(float gain) {
        stateLock.lock();
        try {
            cutsceneFadeGain = Float.isFinite(gain) ? Math.clamp(gain, 0.0f, 1.0f) : 0.0f;
        } finally {
            stateLock.unlock();
        }
    }

    float cutsceneFadeGainForTesting() {
        stateLock.lock();
        try {
            return cutsceneFadeGain;
        } finally {
            stateLock.unlock();
        }
    }

    /** Returns live 1-based {@code (order, row, ended)} cue state for the active cutscene MOD track. */
    CutsceneMusicPosition cutsceneMusicPosition() {
        stateLock.lock();
        try {
            if (cutsceneTrack == null || cutsceneTrack != musicTrack) {
                return new CutsceneMusicPosition(0, 0, true);
            }
            return new CutsceneMusicPosition(
                    cutsceneTrack.orderIndex() + 1, cutsceneTrack.rowIndex() + 1, cutsceneTrack.isStopped());
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Advances the active cutscene MOD sequencer silently by {@code deltaSeconds} when no background audio thread is
     * actively pumping mixer chunks.
     */
    void advanceCutsceneClock(double deltaSeconds) {
        if (!Double.isFinite(deltaSeconds) || deltaSeconds <= 0.0) {
            return;
        }
        stateLock.lock();
        try {
            if (disposed
                    || (running.get() && backendEnabled)
                    || cutsceneTrack == null
                    || cutsceneTrack != musicTrack
                    || cutsceneTrack.isStopped()) {
                return;
            }
            double totalFrames = cutsceneClockRemainder + (deltaSeconds * SAMPLE_RATE_HZ);
            int frames = (int) Math.floor(totalFrames);
            cutsceneClockRemainder = totalFrames - frames;
            if (frames > 0) {
                advanceCutsceneTrackLocked(frames);
            }
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Starts looping a dedicated interaction or cutscene music cue (accepting either a logical key like {@code "talk"}
     * or a canonical member path like {@code "ANIM/TALK.SPD"}) in the preferred {@link MusicFormat}.
     */
    boolean playInteractionMusic(AdmittedMediaSet mediaSet, String pathOrKey) {
        Objects.requireNonNull(pathOrKey, "pathOrKey");
        if (mediaSet == null || (!synchronousMixingMode && !isBackendEnabled())) {
            return false;
        }
        String trackKey = normaliseTrackKey(pathOrKey);
        boolean forcedModCue = "endseq".equals(trackKey);
        MusicFormat targetFormat;
        stateLock.lock();
        try {
            if (disposed) {
                return false;
            }
            targetFormat = forcedModCue ? MusicFormat.MOD : preferences.musicFormat();
            if (trackKey.equals(activeTrackKey)
                    && activeMusicFormat == targetFormat
                    && musicTrack != null
                    && !musicTrack.isStopped()) {
                boolean dspEnabled = this.preferences.musicDspEnabled();
                musicTrack.setDspEnhanced(dspEnabled);
                musicDsp.setProfile(toDspProfile(targetFormat));
                musicDsp.setEnabled(dspEnabled);
                if (!synchronousMixingMode && !ensureAudioLoopLocked()) {
                    rollbackMusicLocked();
                    return false;
                }
                return true;
            }
        } finally {
            stateLock.unlock();
        }
        Optional<MusicAsset> assetOpt = resolveTrackAsset(trackKey, targetFormat);
        if (assetOpt.isEmpty()) {
            return false;
        }
        MusicAsset asset = assetOpt.get();
        String resolvedPath = asset.canonicalRelativePath();
        if (!forcedModCue && mediaSet.findMember(asset).isEmpty()) {
            return false;
        }
        StreamingMusicTrack nextTrack = openTrack(mediaSet, asset);
        stateLock.lock();
        try {
            if (disposed) {
                nextTrack.stop();
                return false;
            }
            if (this.musicTrack != null) {
                this.musicTrack.stop();
            }
            this.requestedTrack = AudioPreferences.TRACK_STOPPED;
            this.activeMusicFormat = targetFormat;
            this.activeTrackKey = trackKey;
            this.activeMusicPath = resolvedPath;
            this.heroVoiceHeld = false;
            this.cutsceneTrack = null;
            this.cutsceneFadeGain = 1.0f;
            this.cutsceneClockRemainder = 0.0;
            configureLoadedTrackDspLocked(nextTrack, targetFormat);
            this.musicTrack = nextTrack;
            if (!synchronousMixingMode && !ensureAudioLoopLocked()) {
                rollbackMusicLocked();
                return false;
            }
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Switches between {@link MusicFormat#MOD} and {@link MusicFormat#FM} immediately without altering the current
     * track selection or tray state. If music is currently playing, swaps the active track to the new format
     * seamlessly.
     */
    boolean switchMusicFormat(AdmittedMediaSet mediaSet, MusicFormat targetFormat) {
        Objects.requireNonNull(targetFormat, "targetFormat");
        String currentKey;
        int currentRequestedTrack;
        boolean currentHoldHeroVoice;
        stateLock.lock();
        try {
            if (disposed) {
                return false;
            }
            if (cutsceneTrack != null && cutsceneTrack == musicTrack) {
                this.preferences = this.preferences.withMusicFormat(targetFormat);
                return true;
            }
            if (musicTrack == null || musicTrack.isStopped() || activeTrackKey.isEmpty()) {
                if (mediaSet != null && !hasCampaignFormatMedia(mediaSet, targetFormat)) {
                    return false;
                }
                this.preferences = this.preferences.withMusicFormat(targetFormat);
                this.activeMusicFormat = targetFormat;
                this.musicDsp.setProfile(toDspProfile(targetFormat));
                this.musicDsp.resetDelayLines();
                return true;
            }
            if (this.activeMusicFormat == targetFormat && this.preferences.musicFormat() == targetFormat) {
                this.musicDsp.setProfile(toDspProfile(targetFormat));
                return true;
            }
            currentKey = this.activeTrackKey;
            currentRequestedTrack = this.requestedTrack;
            currentHoldHeroVoice = this.heroVoiceHeld;
        } finally {
            stateLock.unlock();
        }
        if (mediaSet == null || (!synchronousMixingMode && !isBackendEnabled())) {
            return false;
        }
        MusicFormat playbackFormat = "endseq".equals(currentKey) ? MusicFormat.MOD : targetFormat;
        Optional<MusicAsset> assetOpt = resolveTrackAsset(currentKey, playbackFormat);
        if (assetOpt.isEmpty() || mediaSet.findMember(assetOpt.get()).isEmpty()) {
            return false;
        }
        MusicAsset asset = assetOpt.get();
        String resolvedPath = asset.canonicalRelativePath();
        StreamingMusicTrack nextTrack = openTrack(mediaSet, asset);
        if (ENTRY_MENU_TRACK_KEY.equals(currentKey)) {
            nextTrack.setSampleMuted(HERO_VOICE_SAMPLE_NUMBER, currentHoldHeroVoice);
        }
        stateLock.lock();
        try {
            if (disposed) {
                nextTrack.stop();
                return false;
            }
            AudioPreferences previousPrefs = this.preferences;
            MusicFormat previousFormat = this.activeMusicFormat;
            this.preferences = this.preferences.withMusicFormat(targetFormat);
            if (!currentKey.equals(this.activeTrackKey) || this.musicTrack == null || this.musicTrack.isStopped()) {
                nextTrack.stop();
                this.activeMusicFormat = playbackFormat;
                this.musicDsp.setProfile(toDspProfile(playbackFormat));
                this.musicDsp.resetDelayLines();
                return true;
            }
            this.musicTrack.stop();
            configureLoadedTrackDspLocked(nextTrack, playbackFormat);
            this.activeMusicFormat = playbackFormat;
            this.activeMusicPath = resolvedPath;
            this.requestedTrack = currentRequestedTrack;
            this.heroVoiceHeld = currentHoldHeroVoice;
            this.cutsceneTrack = null;
            this.cutsceneFadeGain = 1.0f;
            this.cutsceneClockRemainder = 0.0;
            this.musicTrack = nextTrack;
            if (!synchronousMixingMode && !ensureAudioLoopLocked()) {
                rollbackMusicLocked();
                this.preferences = previousPrefs;
                this.activeMusicFormat = previousFormat;
                this.musicDsp.setProfile(toDspProfile(previousFormat));
                this.musicDsp.setEnabled(previousPrefs.musicDspEnabled());
                this.musicDsp.resetDelayLines();
                return false;
            }
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    /** Halts any active background music track without affecting SFX voices. */
    void stopMusic() {
        stateLock.lock();
        try {
            rollbackMusicLocked();
        } finally {
            stateLock.unlock();
        }
    }

    private void rollbackMusicLocked() {
        requestedTrack = AudioPreferences.TRACK_STOPPED;
        activeTrackKey = "";
        activeMusicPath = "";
        heroVoiceHeld = false;
        cutsceneTrack = null;
        cutsceneFadeGain = 1.0f;
        cutsceneClockRemainder = 0.0;
        if (musicTrack != null) {
            musicTrack.stop();
            musicTrack = null;
        }
        musicDsp.resetDelayLines();
    }

    private void configureLoadedTrackDspLocked(StreamingMusicTrack track, MusicFormat format) {
        boolean dspEnabled = preferences.musicDspEnabled();
        track.setDspEnhanced(dspEnabled);
        if (dspEnabled) {
            track.reset();
        }
        musicDsp.setProfile(toDspProfile(format));
        musicDsp.setEnabled(dspEnabled);
        musicDsp.resetDelayLines();
    }

    private static MusicDspProcessor.Profile toDspProfile(MusicFormat format) {
        return format == MusicFormat.FM ? MusicDspProcessor.Profile.FM : MusicDspProcessor.Profile.MOD;
    }

    private StreamingMusicTrack openTrack(AdmittedMediaSet mediaSet, MusicAsset asset) {
        return switch (asset) {
            case ModuleMusicAsset mod -> mediaRoles.openMusicTrack(mediaSet, mod, SAMPLE_RATE_HZ);
            case AdlibTrackAsset fm -> mediaRoles.openAdlibMusicTrack(mediaSet, fm, SAMPLE_RATE_HZ);
        };
    }

    private static boolean hasCampaignFormatMedia(AdmittedMediaSet mediaSet, MusicFormat format) {
        boolean hasMain1 =
                resolveTrackAsset("main1", format).flatMap(mediaSet::findMember).isPresent();
        boolean hasMain2 =
                resolveTrackAsset("main2", format).flatMap(mediaSet::findMember).isPresent();
        return hasMain1 || hasMain2;
    }

    private static boolean isInteractionTrackKey(String trackKey) {
        return "talk".equals(trackKey)
                || "earth".equals(trackKey)
                || "atv1".equals(trackKey)
                || "atv2".equals(trackKey)
                || "atv3".equals(trackKey)
                || "atv4".equals(trackKey)
                || "atv5".equals(trackKey)
                || "space".equals(trackKey)
                || "failure".equals(trackKey)
                || "endseq".equals(trackKey);
    }

    /** Plays a named sound effect ({@code SOUND/<NAME>.SMP}) when non-blank and sound effects are enabled. */
    void playSfx(AdmittedMediaSet mediaSet, String baseSfxName) {
        playSfxWithKind(mediaSet, baseSfxName, VoiceKind.REGULAR, 0);
    }

    /** Plays a typed UI sound effect ({@code SOUND/<NAME>.SMP}) when sound effects are enabled. */
    void playSfx(AdmittedMediaSet mediaSet, UiSfxAsset asset) {
        Objects.requireNonNull(asset, "asset");
        playSfxAssetWithKind(mediaSet, asset, asset.cueName(), VoiceKind.REGULAR, 0);
    }

    /** Plays a hero-selection cue ({@code SELECT1..3.SMP}) on a dedicated single voice replacing any prior cue. */
    void playHeroSelectSfx(AdmittedMediaSet mediaSet, UiSfxAsset asset) {
        Objects.requireNonNull(asset, "asset");
        playSfxAssetWithKind(mediaSet, asset, asset.cueName(), VoiceKind.HERO_SELECT, 0);
    }

    /** Stops any active hero-selection sound effect cue without disturbing other audio voices. */
    void stopHeroSelectSfx() {
        stateLock.lock();
        try {
            activeVoices.removeIf(v -> v.kind == VoiceKind.HERO_SELECT);
        } finally {
            stateLock.unlock();
        }
    }

    /** Plays a numbered war cinema sound effect ({@code SOUND2/WARSND<n>.SMP}) for {@code n} in {@code 1..45}. */
    void playWarSfx(AdmittedMediaSet mediaSet, int warSoundId) {
        SpaceWarSfxAsset.tryOf(warSoundId)
                .ifPresent(asset -> playSfxAssetWithKind(mediaSet, asset, "warsnd" + warSoundId, VoiceKind.REGULAR, 0));
    }

    /** Plays a numbered ground battle sound effect ({@code SOUND3/GRSND<n>.SMP}). */
    void playGroundSfx(AdmittedMediaSet mediaSet, int groundSoundId) {
        GroundWarSfxAsset.tryOf(groundSoundId)
                .ifPresent(
                        asset -> playSfxAssetWithKind(mediaSet, asset, "grsnd" + groundSoundId, VoiceKind.REGULAR, 0));
    }

    /** Halts any regular sound effect voices (used when a full-screen cutscene ends or skips). */
    void stopRegularVoices() {
        stateLock.lock();
        try {
            activeVoices.removeIf(v -> v.kind == VoiceKind.REGULAR);
        } finally {
            stateLock.unlock();
        }
    }

    /** Plays the short typewriter chirp ({@code SOUND/KIIRO.SMP}) on a single-voice channel without stacking. */
    void playTypewriterChirp(AdmittedMediaSet mediaSet) {
        playSfxWithKind(mediaSet, "kiiro", VoiceKind.TYPEWRITER, 0);
    }

    /** Plays a random non-repeating Space Local background sample ({@code SOUND/LOCAL1..8.SMP}) when audio is idle. */
    void tickSpaceLocalAmbient(AdmittedMediaSet mediaSet) {
        if (mediaSet == null) {
            return;
        }
        int pick;
        stateLock.lock();
        try {
            if (disposed
                    || !soundFxEnabled
                    || preferences.muted()
                    || preferences.effectsVolume() == 0
                    || !activeVoices.isEmpty()) {
                return;
            }
            pick = ambientRandom.nextInt(8) + 1;
            if (pick == lastPubAmbientIndex) {
                pick = (pick % 8) + 1;
            }
        } finally {
            stateLock.unlock();
        }
        playSfxWithKind(mediaSet, "local" + pick, VoiceKind.AMBIENT, pick);
    }

    /** Stops any active Space Local background sample without interrupting regular SFX or Disk music. */
    void stopAmbientSfx() {
        stateLock.lock();
        try {
            activeVoices.removeIf(v -> v.kind == VoiceKind.AMBIENT);
        } finally {
            stateLock.unlock();
        }
    }

    List<String> sfxHistoryForTesting() {
        stateLock.lock();
        try {
            return List.copyOf(playedSfxLogForTesting);
        } finally {
            stateLock.unlock();
        }
    }

    void clearSfxHistoryForTesting() {
        stateLock.lock();
        try {
            playedSfxLogForTesting.clear();
        } finally {
            stateLock.unlock();
        }
    }

    void drainVoicesForTesting() {
        stateLock.lock();
        try {
            activeVoices.clear();
        } finally {
            stateLock.unlock();
        }
    }

    boolean hasActiveAmbientVoiceForTesting() {
        stateLock.lock();
        try {
            for (ActiveSfxVoice v : activeVoices) {
                if (v.kind == VoiceKind.AMBIENT) {
                    return true;
                }
            }
            return false;
        } finally {
            stateLock.unlock();
        }
    }

    boolean hasActiveTypewriterVoiceForTesting() {
        stateLock.lock();
        try {
            for (ActiveSfxVoice v : activeVoices) {
                if (v.kind == VoiceKind.TYPEWRITER) {
                    return true;
                }
            }
            return false;
        } finally {
            stateLock.unlock();
        }
    }

    int activeVoiceCountForTesting() {
        stateLock.lock();
        try {
            return activeVoices.size();
        } finally {
            stateLock.unlock();
        }
    }

    int lastPubAmbientIndexForTesting() {
        stateLock.lock();
        try {
            return lastPubAmbientIndex;
        } finally {
            stateLock.unlock();
        }
    }

    private void playSfxWithKind(AdmittedMediaSet mediaSet, String baseSfxName, VoiceKind kind, int ambientIndex) {
        if (mediaSet == null || baseSfxName == null || baseSfxName.isBlank()) {
            return;
        }
        String normalised = baseSfxName.trim().toLowerCase(Locale.ROOT);
        UiSfxAsset.fromCueName(baseSfxName)
                .ifPresent(asset -> playSfxAssetWithKind(mediaSet, asset, normalised, kind, ambientIndex));
    }

    private void playSfxAssetWithKind(
            AdmittedMediaSet mediaSet, SfxAsset asset, String normalised, VoiceKind kind, int ambientIndex) {
        if (mediaSet == null || asset == null || mediaSet.findMember(asset).isEmpty()) {
            return;
        }
        PreparedSfxClip clip = mediaRoles.prepareSfxClip(mediaSet, asset);
        stateLock.lock();
        try {
            if (disposed || !soundFxEnabled || preferences.muted() || preferences.effectsVolume() == 0) {
                return;
            }
            if (kind == VoiceKind.AMBIENT && !activeVoices.isEmpty()) {
                return;
            }
            boolean livePlayback = synchronousMixingMode || ensureAudioLoopLocked();
            if (!livePlayback) {
                playedSfxLogForTesting.add(normalised);
                return;
            }
            if (cachedBinding != mediaSet) {
                resampledSfxCache.clear();
                cachedBinding = mediaSet;
            }
            String cacheKey = asset.canonicalRelativePath();
            CachedResampledSfx cached = resampledSfxCache.get(cacheKey);
            short[] resampled;
            if (cached != null && cached.sourceClip() == clip) {
                resampled = cached.stereoPcm();
            } else {
                resampled = clip.resampleToStereo(SAMPLE_RATE_HZ);
                resampledSfxCache.put(cacheKey, new CachedResampledSfx(clip, resampled));
            }
            if (kind == VoiceKind.TYPEWRITER) {
                activeVoices.removeIf(v -> v.kind == VoiceKind.TYPEWRITER);
            } else if (kind == VoiceKind.HERO_SELECT) {
                activeVoices.removeIf(v -> v.kind == VoiceKind.HERO_SELECT);
            }
            if (kind == VoiceKind.AMBIENT && ambientIndex >= 1) {
                lastPubAmbientIndex = ambientIndex;
            }
            if (activeVoices.size() < 16) {
                activeVoices.add(new ActiveSfxVoice(kind, resampled));
            }
            playedSfxLogForTesting.add(normalised);
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Deterministically mixes {@code frameCount} interleaved stereo frames into {@code stereoOut} for audio output or
     * unit testing without invoking hardware playback.
     */
    int mixNextChunkForTesting(short[] stereoOut, int frameCount) {
        Objects.requireNonNull(stereoOut, "stereoOut");
        if (frameCount < 0 || frameCount > stereoOut.length / 2) {
            throw new IllegalArgumentException("Insufficient buffer for " + frameCount + " frames");
        }
        stateLock.lock();
        try {
            if (preferences.muted() || disposed) {
                Arrays.fill(stereoOut, 0, frameCount * 2, (short) 0);
                if (!disposed && cutsceneTrack != null && cutsceneTrack == musicTrack && !cutsceneTrack.isStopped()) {
                    advanceCutsceneTrackLocked(frameCount);
                }
                advanceStoppedStateLocked(frameCount);
                return frameCount;
            }
            boolean musicActive = musicTrack != null && !musicTrack.isStopped();
            boolean isCutscene = cutsceneTrack != null && cutsceneTrack == musicTrack;
            double musicGain =
                    musicActive ? (preferences.musicVolume() / 100.0) * (isCutscene ? cutsceneFadeGain : 1.0) : 0.0;
            if (musicActive) {
                if (scratchMusicBuf.length < frameCount * 2) {
                    scratchMusicBuf = new short[frameCount * 2];
                }
                musicTrack.mixFrames(scratchMusicBuf, frameCount);
                musicDsp.processStereo(scratchMusicBuf, frameCount);
            }
            double sfxGain = soundFxEnabled ? preferences.effectsVolume() / 100.0 : 0.0;
            for (int f = 0; f < frameCount; f++) {
                int idx = f * 2;
                double left = musicActive ? scratchMusicBuf[idx] * musicGain : 0.0;
                double right = musicActive ? scratchMusicBuf[idx + 1] * musicGain : 0.0;
                if (sfxGain > 0.0 && !activeVoices.isEmpty()) {
                    for (ActiveSfxVoice v : activeVoices) {
                        int sIdx = v.sampleOffset;
                        if (sIdx + 1 < v.stereoPcm.length) {
                            left += v.stereoPcm[sIdx] * sfxGain;
                            right += v.stereoPcm[sIdx + 1] * sfxGain;
                            v.sampleOffset = sIdx + 2;
                        }
                    }
                }
                stereoOut[idx] = clampS16(left);
                stereoOut[idx + 1] = clampS16(right);
            }
            if (sfxGain <= 0.0) {
                advanceStoppedStateLocked(frameCount);
            } else {
                Iterator<ActiveSfxVoice> it = activeVoices.iterator();
                while (it.hasNext()) {
                    ActiveSfxVoice v = it.next();
                    if (v.sampleOffset >= v.stereoPcm.length) {
                        it.remove();
                    }
                }
            }
            return frameCount;
        } finally {
            stateLock.unlock();
        }
    }

    private void advanceCutsceneTrackLocked(int totalFrames) {
        int remaining = totalFrames;
        while (remaining > 0 && cutsceneTrack != null && !cutsceneTrack.isStopped()) {
            int chunk = Math.min(remaining, CHUNK_FRAMES);
            if (scratchMusicBuf.length < chunk * 2) {
                scratchMusicBuf = new short[chunk * 2];
            }
            cutsceneTrack.mixFrames(scratchMusicBuf, chunk);
            remaining -= chunk;
        }
    }

    private void advanceStoppedStateLocked(int frameCount) {
        if (!activeVoices.isEmpty()) {
            Iterator<ActiveSfxVoice> it = activeVoices.iterator();
            while (it.hasNext()) {
                ActiveSfxVoice v = it.next();
                v.sampleOffset += frameCount * 2;
                if (v.sampleOffset >= v.stereoPcm.length) {
                    it.remove();
                }
            }
        }
    }

    private boolean ensureAudioLoopLocked() {
        if (disposed || synchronousMixingMode || !backendEnabled) {
            return false;
        }
        if (!deviceAttempted) {
            deviceAttempted = true;
            try {
                device = deviceFactory.create(SAMPLE_RATE_HZ, false);
            } catch (RuntimeException ex) {
                backendEnabled = false;
                device = null;
                OperationalFailure.report(LOG, Level.WARN, "Desktop audio output unavailable; muting backend", ex);
                return false;
            }
        }
        if (device == null) {
            return false;
        }
        if (running.compareAndSet(false, true)) {
            audioThread = new Thread(this::runAudioLoop, "openreunion-audio");
            audioThread.setDaemon(true);
            audioThread.start();
        }
        return true;
    }

    private void runAudioLoop() {
        short[] chunk = new short[CHUNK_FRAMES * 2];
        try {
            while (running.get()) {
                boolean hasActiveAudio;
                stateLock.lock();
                try {
                    hasActiveAudio = !disposed
                            && backendEnabled
                            && device != null
                            && ((musicTrack != null && !musicTrack.isStopped()) || !activeVoices.isEmpty());
                } finally {
                    stateLock.unlock();
                }
                if (!hasActiveAudio) {
                    try {
                        Thread.sleep(15L);
                    } catch (InterruptedException _) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                mixNextChunkForTesting(chunk, CHUNK_FRAMES);
                AudioDevice activeDevice;
                stateLock.lock();
                try {
                    activeDevice = backendEnabled && !disposed ? device : null;
                } finally {
                    stateLock.unlock();
                }
                if (activeDevice == null) {
                    break;
                }
                try {
                    activeDevice.writeSamples(chunk, 0, chunk.length);
                } catch (RuntimeException ex) {
                    stateLock.lock();
                    try {
                        backendEnabled = false;
                    } finally {
                        stateLock.unlock();
                    }
                    OperationalFailure.report(LOG, Level.WARN, "Audio device write failed; muting desktop audio", ex);
                    break;
                }
            }
        } finally {
            running.set(false);
        }
    }

    @Override
    public void close() {
        dispose();
    }

    void dispose() {
        Thread threadToJoin;
        AudioDevice deviceToDispose;
        stateLock.lock();
        try {
            if (disposed) {
                return;
            }
            disposed = true;
            backendEnabled = false;
            running.set(false);
            requestedTrack = AudioPreferences.TRACK_STOPPED;
            activeTrackKey = "";
            activeMusicPath = "";
            heroVoiceHeld = false;
            cutsceneTrack = null;
            cutsceneFadeGain = 1.0f;
            cutsceneClockRemainder = 0.0;
            if (musicTrack != null) {
                musicTrack.stop();
                musicTrack = null;
            }
            musicDsp.resetDelayLines();
            activeVoices.clear();
            resampledSfxCache.clear();
            cachedBinding = null;
            threadToJoin = audioThread;
            audioThread = null;
            deviceToDispose = device;
            device = null;
        } finally {
            stateLock.unlock();
        }
        if (threadToJoin != null && threadToJoin != Thread.currentThread()) {
            threadToJoin.interrupt();
            try {
                threadToJoin.join(500L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }
        if (deviceToDispose != null) {
            try {
                deviceToDispose.dispose();
            } catch (RuntimeException ex) {
                LOG.debug("Ignoring audio device disposal error", ex);
            }
        }
    }

    private static short clampS16(double sample) {
        return (short) Math.clamp(Math.round(sample), Short.MIN_VALUE, Short.MAX_VALUE);
    }
}
