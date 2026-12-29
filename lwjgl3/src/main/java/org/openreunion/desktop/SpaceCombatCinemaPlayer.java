package org.openreunion.desktop;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.CombatAnimAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.WarAnimScriptTable;

/**
 * Presentation-only space-combat right-pane weapon cinema player ({@code WAR/ANIM/ANIM.DEF} and
 * {@code WAR/WAR/SA1..25.ANI}) driven on a disposable {@link SplittableRandom} stream isolated from gameplay RNG.
 */
final class SpaceCombatCinemaPlayer {
    static final int RIGHT_X = 160;
    static final int RIGHT_Y = 49;
    static final int RIGHT_W = 160;
    static final int RIGHT_H = 151;
    private static final int CLEAR_COLOUR = 0x40;
    private static final byte CLEAR_COLOUR_BYTE = (byte) CLEAR_COLOUR;
    private static final int FIRST_DECK_SCRIPT = 2;

    /** Pane-local clip and placement rectangle for one space-combat weapon animation ({@code 1..25}). */
    record CinemaFrameLayout(int paneX, int paneY, int width, int height) {
        private static final CinemaFrameLayout[] LAYOUTS = {
            new CinemaFrameLayout(40, 41, 66, 61),
            new CinemaFrameLayout(0, 0, 160, 151),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 0, 160, 151),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 30, 160, 91),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(32, 31, 96, 91),
            new CinemaFrameLayout(66, 32, 42, 43),
            new CinemaFrameLayout(0, 0, 160, 151),
            new CinemaFrameLayout(0, 0, 160, 149),
            new CinemaFrameLayout(0, 5, 160, 141),
            new CinemaFrameLayout(0, 0, 160, 151),
            new CinemaFrameLayout(0, 0, 158, 149),
            new CinemaFrameLayout(0, 41, 160, 68),
            new CinemaFrameLayout(0, 6, 160, 135),
            new CinemaFrameLayout(0, 0, 160, 151),
            new CinemaFrameLayout(0, 6, 160, 141),
            new CinemaFrameLayout(0, 0, 160, 149),
            new CinemaFrameLayout(0, 0, 158, 151)
        };

        CinemaFrameLayout {
            if (paneX < 0 || paneY < 0) {
                throw new IllegalArgumentException("Pane origin cannot be negative: (" + paneX + ", " + paneY + ")");
            }
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("Frame dimensions must be positive: " + width + "x" + height);
            }
            if (paneX + width > RIGHT_W || paneY + height > RIGHT_H) {
                throw new IllegalArgumentException(
                        "Frame exceeds right pane bounds: (" + paneX + ", " + paneY + ") " + width + "x" + height);
            }
        }

        static CinemaFrameLayout forAnimation(int animId) {
            if (animId < 1 || animId > LAYOUTS.length) {
                throw new IllegalArgumentException("animId out of range 1.." + LAYOUTS.length + ": " + animId);
            }
            return LAYOUTS[animId - 1];
        }
    }

    /** Tracks the inward rectangular clearing wipe between cinema scripts using pane-local inset coordinates. */
    static final class CurtainWipe {
        static final int STEP_PX = 10;
        private static final int EDGE_THICKNESS_PX = STEP_PX + 1;
        private static final int FINAL_FILL_SPAN_PX = (2 * STEP_PX) + 1;

        @FunctionalInterface
        interface RectFiller {
            void fill(int localX, int localY, int width, int height);
        }

        private boolean active;
        private int inset;

        boolean isActive() {
            return active;
        }

        int inset() {
            return inset;
        }

        void start() {
            active = true;
            inset = 0;
        }

        void cancel() {
            active = false;
            inset = 0;
        }

        boolean advance(RectFiller filler) {
            Objects.requireNonNull(filler, "filler");
            if (!active) {
                return false;
            }
            int remainingW = RIGHT_W - (2 * inset);
            int remainingH = RIGHT_H - (2 * inset);
            if (remainingW <= FINAL_FILL_SPAN_PX || remainingH <= FINAL_FILL_SPAN_PX) {
                filler.fill(inset, inset, remainingW, remainingH);
                cancel();
            } else {
                int bottomY = inset + remainingH - EDGE_THICKNESS_PX;
                int rightX = inset + remainingW - EDGE_THICKNESS_PX;
                filler.fill(inset, inset, remainingW, STEP_PX);
                filler.fill(inset, bottomY, remainingW, EDGE_THICKNESS_PX);
                filler.fill(inset, inset, STEP_PX, remainingH);
                filler.fill(rightX, inset, EDGE_THICKNESS_PX, remainingH);
                inset += STEP_PX;
            }
            return true;
        }
    }

    /** Shuffled cycle deck over script IDs {@code 2..25} ensuring full coverage without repeats before reshuffling. */
    static final class ScriptDeck {
        private final int[] order = new int[WarAnimScriptTable.SCRIPT_COUNT - FIRST_DECK_SCRIPT + 1];
        private int size;
        private int cursor;

        void resetExcluding(int excludedScript, SplittableRandom rng) {
            if (excludedScript < 1 || excludedScript > WarAnimScriptTable.SCRIPT_COUNT) {
                throw new IllegalArgumentException(
                        "excludedScript out of range 1.." + WarAnimScriptTable.SCRIPT_COUNT + ": " + excludedScript);
            }
            Objects.requireNonNull(rng, "rng");
            size = 0;
            for (int id = FIRST_DECK_SCRIPT; id <= WarAnimScriptTable.SCRIPT_COUNT; id++) {
                if (id != excludedScript) {
                    order[size++] = id;
                }
            }
            shuffle(rng);
            cursor = 0;
        }

        int drawNext(SplittableRandom rng) {
            Objects.requireNonNull(rng, "rng");
            if (cursor >= size) {
                refillAll(rng);
            }
            return order[cursor++];
        }

        private void refillAll(SplittableRandom rng) {
            size = 0;
            for (int id = FIRST_DECK_SCRIPT; id <= WarAnimScriptTable.SCRIPT_COUNT; id++) {
                order[size++] = id;
            }
            shuffle(rng);
            cursor = 0;
        }

        private void shuffle(SplittableRandom rng) {
            for (int i = size - 1; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                int tmp = order[i];
                order[i] = order[j];
                order[j] = tmp;
            }
        }
    }

    private final SplittableRandom rng;
    private final byte[] rightPane = new byte[RIGHT_W * RIGHT_H];
    private final boolean[] rightPaneWritten = new boolean[RIGHT_W * RIGHT_H];
    private final ScriptDeck scriptDeck = new ScriptDeck();
    private final CurtainWipe curtainWipe = new CurtainWipe();

    private long activeBattleId = -1L;
    private int script;
    private int scriptStep;
    private long imageRevision;
    private int scriptDelay;
    private int repeatsLeft;
    private WarAnimScriptTable table;

    SpaceCombatCinemaPlayer() {
        this(new SplittableRandom());
    }

    SpaceCombatCinemaPlayer(SplittableRandom rng) {
        this.rng = Objects.requireNonNull(rng, "rng");
        Arrays.fill(rightPane, CLEAR_COLOUR_BYTE);
    }

    static int extraRepeatsForScript(int scriptNumber) {
        if (scriptNumber < 1 || scriptNumber > WarAnimScriptTable.SCRIPT_COUNT) {
            throw new IllegalArgumentException(
                    "scriptNumber out of range 1.." + WarAnimScriptTable.SCRIPT_COUNT + ": " + scriptNumber);
        }
        return switch (scriptNumber) {
            case 3 -> 2;
            case 15 -> 3;
            default -> 0;
        };
    }

    long imageRevision() {
        return imageRevision;
    }

    /** Starts right-pane cinema playback for {@code battleId}, keeping missing war cinema assets a safe no-op. */
    void startBattle(long battleId, MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        Arrays.fill(rightPane, CLEAR_COLOUR_BYTE);
        Arrays.fill(rightPaneWritten, false);
        imageRevision++;
        activeBattleId = battleId;
        curtainWipe.cancel();
        script = 0;
        scriptStep = 0;
        scriptDelay = 0;
        repeatsLeft = 0;
        table = null;
        if (mediaSet == null
                || repo == null
                || mediaSet.findMember(BinaryDataAsset.WAR_ANIM_SCRIPTS).isEmpty()) {
            return;
        }
        table = repo.readWarAnimDef(mediaSet);
        int initial = rng.nextInt(WarAnimScriptTable.SCRIPT_COUNT) + 1;
        loadScript(initial);
        scriptDeck.resetExcluding(initial, rng);
    }

    /** Advances one 60 Hz tick of curtain wipe and script animation/SFX playback. */
    void tick(MediaRoleRepository repo, AdmittedMediaSet mediaSet, DesktopAudioController audio) {
        boolean wipeAdvanced = curtainWipe.advance(this::fillPaneRect);
        if (wipeAdvanced) {
            imageRevision++;
        }
        if (script == 0 || table == null || mediaSet == null || repo == null) {
            return;
        }
        if (scriptDelay > 0) {
            scriptDelay--;
            return;
        }
        scriptStep++;
        List<WarAnimScriptTable.Step> steps = table.script(script);
        if (scriptStep > steps.size()) {
            if (repeatsLeft == 0) {
                int next = scriptDeck.drawNext(rng);
                if (next != script) {
                    restartScript(next);
                    return;
                }
            } else {
                repeatsLeft--;
            }
            scriptStep = 1;
        }
        if (scriptStep >= 1 && scriptStep <= steps.size()) {
            playStep(steps.get(scriptStep - 1), repo, mediaSet, audio);
        }
    }

    /** Copies any painted or curtain-cleared right-pane pixels onto the shared {@code 320x200} canvas. */
    void blitToCanvas(IndexedCanvas canvas) {
        for (int y = 0; y < RIGHT_H; y++) {
            int rowBase = y * RIGHT_W;
            for (int x = 0; x < RIGHT_W; x++) {
                int idx = rowBase + x;
                if (rightPaneWritten[idx]) {
                    canvas.setPixel(RIGHT_X + x, RIGHT_Y + y, rightPane[idx] & 0xFF);
                }
            }
        }
    }

    /** Clears all cached animation state and restores untouched backdrop state for the right pane. */
    void reset() {
        activeBattleId = -1L;
        script = 0;
        scriptStep = 0;
        scriptDelay = 0;
        repeatsLeft = 0;
        curtainWipe.cancel();
        table = null;
        Arrays.fill(rightPane, CLEAR_COLOUR_BYTE);
        Arrays.fill(rightPaneWritten, false);
        imageRevision++;
    }

    boolean isActiveForBattle(long battleId) {
        return activeBattleId == battleId;
    }

    int currentScript() {
        return script;
    }

    boolean hasNonCurtainPixels() {
        for (int i = 0; i < rightPane.length; i++) {
            if (rightPaneWritten[i] && (rightPane[i] & 0xFF) != CLEAR_COLOUR) {
                return true;
            }
        }
        return false;
    }

    private void loadScript(int scriptNumber) {
        script = scriptNumber;
        scriptStep = 0;
        scriptDelay = 0;
        repeatsLeft = extraRepeatsForScript(scriptNumber);
    }

    private void restartScript(int nextScript) {
        curtainWipe.start();
        loadScript(nextScript);
        scriptDelay = 10 + rng.nextInt(10);
    }

    private void playStep(
            WarAnimScriptTable.Step step,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DesktopAudioController audio) {
        int animId = step.animId();
        if (animId > 0) {
            CombatAnimAsset weaponAsset = CombatAnimAsset.spaceWeapon(animId);
            List<IndexedPicture> frames = repo.readAnimFramesFirstFrame(mediaSet, weaponAsset);
            if (!frames.isEmpty()) {
                CinemaFrameLayout layout = CinemaFrameLayout.forAnimation(animId);
                int frameIdx = Math.clamp(step.frameNumber() - 1, 0, frames.size() - 1);
                IndexedPicture frame = frames.get(frameIdx);
                imageRevision++;
                int copyW = Math.min(layout.width(), frame.width());
                int copyH = Math.min(layout.height(), frame.height());
                for (int y = 0; y < copyH; y++) {
                    int rowBase = (layout.paneY() + y) * RIGHT_W;
                    for (int x = 0; x < copyW; x++) {
                        int idx = rowBase + layout.paneX() + x;
                        rightPane[idx] = (byte) ((frame.indexAt(x, y) + CLEAR_COLOUR) & 0xFF);
                        rightPaneWritten[idx] = true;
                    }
                }
            }
            if (step.soundId() > 0 && audio != null) {
                audio.playWarSfx(mediaSet, step.soundId());
            }
        }
        scriptDelay = step.delayTicks();
    }

    private void fillPaneRect(int localX, int localY, int width, int height) {
        int x0 = Math.max(0, localX);
        int y0 = Math.max(0, localY);
        int x1 = Math.min(RIGHT_W, localX + width);
        int y1 = Math.min(RIGHT_H, localY + height);
        for (int y = y0; y < y1; y++) {
            int rowBase = y * RIGHT_W;
            for (int x = x0; x < x1; x++) {
                int idx = rowBase + x;
                rightPane[idx] = CLEAR_COLOUR_BYTE;
                rightPaneWritten[idx] = true;
            }
        }
    }
}
