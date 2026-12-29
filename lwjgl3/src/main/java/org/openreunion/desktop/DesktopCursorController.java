package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import java.util.Objects;
import org.lwjgl.glfw.GLFW;
import org.openreunion.session.projection.NavigationScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Coordinates desktop OS pointer visibility against the {@code 320x200} composited viewport.
 *
 * <p>Hides the OS pointer only when focused and actively hovering inside a live {@code 320x200} scene viewport,
 * restoring native cursor presentation immediately on focus loss, pause, exit, pre-campaign panels, active directory
 * choosers, letterbox margins, or pointer leave without capturing or warping pointer motion.
 */
final class DesktopCursorController {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopCursorController.class);

    /** Abstraction over LWJGL3/GLFW window focus/hover queries and OS cursor visibility mode updates. */
    interface WindowCursorBridge {
        /** Returns {@code true} when the desktop window currently holds OS input focus. */
        boolean isFocused();

        /** Returns {@code true} when the OS pointer currently hovers over the desktop window. */
        boolean isHovered();

        /** Updates native OS cursor hiding; returns {@code true} when applied cleanly. */
        boolean setCursorHidden(boolean hidden);
    }

    private boolean osCursorHidden;

    /** Returns the default LWJGL3/GLFW window bridge, falling back safely outside native windows. */
    static WindowCursorBridge lwjgl3Bridge() {
        return new WindowCursorBridge() {
            @Override
            public boolean isFocused() {
                if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
                    try {
                        long handle = lwjgl3.getWindow().getWindowHandle();
                        return GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_FOCUSED) == GLFW.GLFW_TRUE;
                    } catch (RuntimeException ex) {
                        LOG.debug("Unable to query GLFW window focus state", ex);
                        return false;
                    }
                }
                return true;
            }

            @Override
            public boolean isHovered() {
                if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
                    try {
                        long handle = lwjgl3.getWindow().getWindowHandle();
                        return GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_HOVERED) == GLFW.GLFW_TRUE;
                    } catch (RuntimeException ex) {
                        LOG.debug("Unable to query GLFW window hover state", ex);
                        return false;
                    }
                }
                return true;
            }

            @Override
            public boolean setCursorHidden(boolean hidden) {
                if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
                    try {
                        long handle = lwjgl3.getWindow().getWindowHandle();
                        int mode = hidden ? GLFW.GLFW_CURSOR_HIDDEN : GLFW.GLFW_CURSOR_NORMAL;
                        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, mode);
                        return true;
                    } catch (RuntimeException ex) {
                        LOG.debug("Unable to update GLFW cursor input mode", ex);
                        return false;
                    }
                }
                return true;
            }
        };
    }

    /**
     * Returns {@code true} for screens composited into the {@code 320x200} framebuffer (where either the software
     * cursor renders or the screen intentionally suppresses all pointers, such as confirmation splashes).
     */
    static boolean isOriginalViewportScreen(NavigationScreen screen) {
        Objects.requireNonNull(screen, "screen");
        return screen != NavigationScreen.MEDIA_BOOTSTRAP
                && screen != NavigationScreen.NEW_GAME_SETUP
                && screen != NavigationScreen.EXITED;
    }

    /** Applies OS cursor visibility if the target state differs from the last confirmed native state. */
    boolean applyVisibility(WindowCursorBridge bridge, boolean shouldHide) {
        Objects.requireNonNull(bridge, "bridge");
        if (shouldHide == osCursorHidden) {
            return false;
        }
        if (!bridge.setCursorHidden(shouldHide)) {
            return false;
        }
        osCursorHidden = shouldHide;
        return true;
    }

    /** Restores normal OS cursor visibility if currently hidden. */
    void restoreNormal(WindowCursorBridge bridge) {
        applyVisibility(bridge, false);
    }

    boolean isOsCursorHidden() {
        return osCursorHidden;
    }
}
