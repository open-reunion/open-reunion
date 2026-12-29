package org.openreunion.desktop.cutscene;

/**
 * Technology-neutral cutscene surface role passed to {@link CutsceneVisualBackend}.
 *
 * <p>Classic VGA backends map {@link #STANDARD} to {@code 320x200} Mode 13h and {@link #SLIDE} to {@code 640x480} Mode
 * 12h. High-resolution backends may render both on a single native framebuffer and use the role solely for
 * clear/preserve or framing decisions.
 */
public enum CutsceneSurfaceKind {
    /** Standard cutscene surface for stills, scrolls, parallax flybys, and animations. */
    STANDARD,
    /** Full-plate illustrated narrative slide surface. */
    SLIDE
}
