package org.openreunion.ui.screen.entry;

import java.util.Optional;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Fixed inclusive hit bands on the 320x200 entry menu canvas.
 *
 * <p>Inclusive x bounds {@code 75..250} pair with inclusive y bands {@code 48..75} (New Game setup), {@code 76..104}
 * (entry Disk), and {@code 105..132} (exit); the bottom-right corner band {@code x=232..315, y=179..196} targets
 * opening-intro replay.
 */
public final class EntryMenuHotspots {
    public static final int SCENE_WIDTH = 320;
    public static final int SCENE_HEIGHT = 200;
    public static final int MIN_X = 75;
    public static final int MAX_X = 250;
    public static final int NEW_GAME_MIN_Y = 48;
    public static final int NEW_GAME_MAX_Y = 75;
    public static final int DISK_MIN_Y = 76;
    public static final int DISK_MAX_Y = 104;
    public static final int EXIT_MIN_Y = 105;
    public static final int EXIT_MAX_Y = 132;
    public static final int REPLAY_INTRO_MIN_X = 232;
    public static final int REPLAY_INTRO_MAX_X = 315;
    public static final int REPLAY_INTRO_MIN_Y = 179;
    public static final int REPLAY_INTRO_MAX_Y = 196;

    private EntryMenuHotspots() {}

    /** Creates a centred uniform viewport for the 320x200 entry scene. */
    public static SceneViewport viewport(double viewportWidth, double viewportHeight) {
        return new SceneViewport(SCENE_WIDTH, SCENE_HEIGHT, viewportWidth, viewportHeight);
    }

    /** Resolves an entry menu semantic action from discrete 320x200 scene coordinates, or empty on miss. */
    public static Optional<EntryMenuAction> resolve(int sceneX, int sceneY) {
        if (sceneX >= REPLAY_INTRO_MIN_X
                && sceneX <= REPLAY_INTRO_MAX_X
                && sceneY >= REPLAY_INTRO_MIN_Y
                && sceneY <= REPLAY_INTRO_MAX_Y) {
            return Optional.of(EntryMenuAction.REPLAY_INTRO);
        }
        if (sceneX < MIN_X || sceneX > MAX_X) {
            return Optional.empty();
        }
        if (sceneY >= NEW_GAME_MIN_Y && sceneY <= NEW_GAME_MAX_Y) {
            return Optional.of(EntryMenuAction.OPEN_NEW_GAME_SETUP);
        }
        if (sceneY >= DISK_MIN_Y && sceneY <= DISK_MAX_Y) {
            return Optional.of(EntryMenuAction.OPEN_ENTRY_DISK);
        }
        if (sceneY >= EXIT_MIN_Y && sceneY <= EXIT_MAX_Y) {
            return Optional.of(EntryMenuAction.REQUEST_EXIT);
        }
        return Optional.empty();
    }
}
