package org.openreunion.media.presentation;

import java.util.Objects;
import org.openreunion.media.format.adlib.AdlibMusicPlayer;
import org.openreunion.media.format.mod.ProTrackerMixer;

/**
 * Stateful streaming music track handle wrapping pure-Java ProTracker MOD and AdLib OPL2 FM synthesis engines inside
 * the presentation boundary so desktop backends never depend directly on {@code media.format.*}. Callers sharing a
 * track across threads must synchronise externally.
 */
public final class StreamingMusicTrack {
    private final Backend backend;

    StreamingMusicTrack(ProTrackerMixer mixer) {
        this.backend = new ModBackend(Objects.requireNonNull(mixer, "mixer"));
    }

    StreamingMusicTrack(AdlibMusicPlayer player) {
        this.backend = new AdlibBackend(Objects.requireNonNull(player, "player"));
    }

    public void setLoopingEnabled(boolean loopingEnabled) {
        backend.setLoopingEnabled(loopingEnabled);
    }

    /** Controls high-quality source resampling on the underlying music synthesiser/mixer. */
    public void setDspEnhanced(boolean dspEnhanced) {
        backend.setDspEnhanced(dspEnhanced);
    }

    /** Mutes or unmutes a single 1-based module instrument slot ({@code 1..31}); no-op for AdLib FM tracks. */
    public void setSampleMuted(int sampleNumber, boolean muted) {
        backend.setSampleMuted(sampleNumber, muted);
    }

    public boolean isStopped() {
        return backend.isStopped();
    }

    public int orderIndex() {
        return backend.orderIndex();
    }

    public int rowIndex() {
        return backend.rowIndex();
    }

    public int bpm() {
        return backend.bpm();
    }

    public void stop() {
        backend.stop();
    }

    public void reset() {
        backend.reset();
    }

    /** Mixes up to {@code frameCount} interleaved stereo signed 16-bit PCM frames into {@code stereoOut}. */
    public int mixFrames(short[] stereoOut, int frameCount) {
        return backend.mixFrames(stereoOut, frameCount);
    }

    private sealed interface Backend permits ModBackend, AdlibBackend {

        void setLoopingEnabled(boolean loopingEnabled);

        void setDspEnhanced(boolean dspEnhanced);

        void setSampleMuted(int sampleNumber, boolean muted);

        boolean isStopped();

        int orderIndex();

        int rowIndex();

        int bpm();

        void stop();

        void reset();

        int mixFrames(short[] stereoOut, int frameCount);
    }

    private static final class ModBackend implements Backend {
        private final ProTrackerMixer mixer;

        ModBackend(ProTrackerMixer mixer) {
            this.mixer = mixer;
        }

        @Override
        public void setLoopingEnabled(boolean loopingEnabled) {
            mixer.setLoopingEnabled(loopingEnabled);
        }

        @Override
        public void setDspEnhanced(boolean dspEnhanced) {
            mixer.setCubicInterpolationEnabled(dspEnhanced);
        }

        @Override
        public void setSampleMuted(int sampleNumber, boolean muted) {
            mixer.setSampleMuted(sampleNumber, muted);
        }

        @Override
        public boolean isStopped() {
            return mixer.isStopped();
        }

        @Override
        public int orderIndex() {
            return mixer.orderIndex();
        }

        @Override
        public int rowIndex() {
            return mixer.rowIndex();
        }

        @Override
        public int bpm() {
            return mixer.bpm();
        }

        @Override
        public void stop() {
            mixer.stop();
        }

        @Override
        public void reset() {
            mixer.reset();
        }

        @Override
        public int mixFrames(short[] stereoOut, int frameCount) {
            return mixer.mixFrames(stereoOut, frameCount);
        }
    }

    private static final class AdlibBackend implements Backend {
        private final AdlibMusicPlayer player;

        AdlibBackend(AdlibMusicPlayer player) {
            this.player = player;
        }

        @Override
        public void setLoopingEnabled(boolean loopingEnabled) {
            player.setLoopingEnabled(loopingEnabled);
        }

        @Override
        public void setDspEnhanced(boolean dspEnhanced) {
            player.setHighQualityResamplingEnabled(dspEnhanced);
        }

        @Override
        public void setSampleMuted(int sampleNumber, boolean muted) {
            // AdLib FM tracks have no separate PCM instrument sample channels to mute.
        }

        @Override
        public boolean isStopped() {
            return player.isStopped();
        }

        @Override
        public int orderIndex() {
            return player.orderIndex();
        }

        @Override
        public int rowIndex() {
            return player.rowIndex();
        }

        @Override
        public int bpm() {
            return 0;
        }

        @Override
        public void stop() {
            player.stop();
        }

        @Override
        public void reset() {
            player.reset();
        }

        @Override
        public int mixFrames(short[] stereoOut, int frameCount) {
            return player.mixFrames(stereoOut, frameCount);
        }
    }
}
