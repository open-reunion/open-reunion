package org.openreunion.desktop.cutscene;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.ui.geometry.ScenePoint;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

/**
 * Manages skip-prompt fade/hold/auto-hide timers, logical-to-scene pointer projection, motion-epsilon tracking across
 * scene resolution switches, release-then-press arming, and hover state.
 */
final class SkipOverlayStateMachine {
    static final double PROMPT_FADE_SECONDS = 0.400;
    static final double INITIAL_PROMPT_HOLD_SECONDS = 3.0;
    static final double INACTIVITY_AUTO_HIDE_SECONDS = 2.5;
    private static final double POINTER_MOVE_EPSILON_LOGICAL = 0.5;

    enum PointerAction {
        NONE,
        SKIP_CURRENT_PHASE
    }

    private enum PromptPhase {
        HIDDEN,
        FADING_IN,
        HOLDING,
        FADING_OUT
    }

    private PromptPhase promptPhase = PromptPhase.HIDDEN;
    private double promptAlpha;
    private double promptHoldRemaining;
    private double pendingHoldDuration = INITIAL_PROMPT_HOLD_SECONDS;
    private boolean pointerArmed;
    private boolean pointerInWindow;
    private boolean pointerInScene;
    private boolean hoveringSkipButton;
    private int pointerSceneX;
    private int pointerSceneY;
    private double lastLogicalPointerX = Double.NaN;
    private double lastLogicalPointerY = Double.NaN;
    private double motionAnchorLogicalX = Double.NaN;
    private double motionAnchorLogicalY = Double.NaN;
    private int lastViewportW;
    private int lastViewportH;
    private int lastFbW;
    private int lastFbH;

    double promptAlpha() {
        return promptAlpha;
    }

    boolean isHoveringSkipButton() {
        return hoveringSkipButton;
    }

    boolean isPointerInScene() {
        return pointerInScene;
    }

    int pointerSceneX() {
        return pointerSceneX;
    }

    int pointerSceneY() {
        return pointerSceneY;
    }

    SkipOverlayState snapshot(SkipPromptKind promptKind) {
        return new SkipOverlayState(
                promptKind, promptAlpha, hoveringSkipButton, pointerInScene, pointerSceneX, pointerSceneY);
    }

    boolean isPointerInWindow() {
        return pointerInWindow;
    }

    void resetForNewSegment() {
        promptAlpha = 0.0;
        promptPhase = PromptPhase.FADING_IN;
        pendingHoldDuration = INITIAL_PROMPT_HOLD_SECONDS;
        promptHoldRemaining = INITIAL_PROMPT_HOLD_SECONDS;
        pointerArmed = false;
        clearPointerTracking();
    }

    void clearForSkipFadeout() {
        promptAlpha = 0.0;
        promptPhase = PromptPhase.HIDDEN;
        hoveringSkipButton = false;
    }

    void resetOnFinish() {
        promptAlpha = 0.0;
        promptPhase = PromptPhase.HIDDEN;
        clearPointerTracking();
    }

    void disarmForSettingsOverlay() {
        pointerArmed = false;
        hoveringSkipButton = false;
    }

    void updateTimers(double dt, boolean skipFadeoutActive) {
        if (skipFadeoutActive || dt <= 0.0) {
            return;
        }
        switch (promptPhase) {
            case HIDDEN -> promptAlpha = 0.0;
            case FADING_IN -> {
                promptAlpha = Math.min(1.0, promptAlpha + (dt / PROMPT_FADE_SECONDS));
                if (promptAlpha >= 1.0) {
                    promptAlpha = 1.0;
                    promptPhase = PromptPhase.HOLDING;
                    promptHoldRemaining = Math.max(promptHoldRemaining, pendingHoldDuration);
                    pendingHoldDuration = INACTIVITY_AUTO_HIDE_SECONDS;
                }
            }
            case HOLDING -> {
                if (hoveringSkipButton) {
                    return;
                }
                promptHoldRemaining -= dt;
                if (promptHoldRemaining <= 0.0) {
                    promptHoldRemaining = 0.0;
                    promptPhase = PromptPhase.FADING_OUT;
                }
            }
            case FADING_OUT -> {
                promptAlpha = Math.max(0.0, promptAlpha - (dt / PROMPT_FADE_SECONDS));
                if (promptAlpha <= 0.0) {
                    promptAlpha = 0.0;
                    promptPhase = PromptPhase.HIDDEN;
                }
            }
        }
    }

    PointerAction observePointer(
            int pressedButtons,
            boolean windowHovered,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            int framebufferW,
            int framebufferH,
            SkipPromptKind promptKind,
            boolean skipFadeoutActive,
            CutsceneVisualBackend backend) {
        Objects.requireNonNull(backend, "backend");
        if (skipFadeoutActive) {
            return PointerAction.NONE;
        }
        int activeButtons = pressedButtons & (PointerButtons.LEFT_BUTTON_BIT | PointerButtons.RIGHT_BUTTON_BIT);
        if (activeButtons == 0) {
            pointerArmed = true;
        }
        if (!windowHovered
                || viewportW <= 0
                || viewportH <= 0
                || !Double.isFinite(logicalX)
                || !Double.isFinite(logicalY)) {
            if (pointerInScene || pointerInWindow) {
                pointerInScene = false;
                hoveringSkipButton = false;
                hidePromptOnLeave();
            }
            clearPointerTracking();
            if (activeButtons != 0) {
                pointerArmed = false;
            }
            return PointerAction.NONE;
        }

        boolean enteredWindowFromOutside = !pointerInWindow || Double.isNaN(motionAnchorLogicalX);
        boolean logicalMoved = !enteredWindowFromOutside
                && (Math.abs(logicalX - motionAnchorLogicalX) > POINTER_MOVE_EPSILON_LOGICAL
                        || Math.abs(logicalY - motionAnchorLogicalY) > POINTER_MOVE_EPSILON_LOGICAL);
        pointerInWindow = true;
        lastLogicalPointerX = logicalX;
        lastLogicalPointerY = logicalY;
        lastViewportW = viewportW;
        lastViewportH = viewportH;
        lastFbW = framebufferW > 0 ? framebufferW : viewportW;
        lastFbH = framebufferH > 0 ? framebufferH : viewportH;
        if (enteredWindowFromOutside || logicalMoved) {
            motionAnchorLogicalX = logicalX;
            motionAnchorLogicalY = logicalY;
        }

        Optional<ScenePoint> mapped = projectPoint(logicalX, logicalY, viewportW, viewportH, lastFbW, lastFbH, backend);
        if (mapped.isEmpty()) {
            pointerInScene = false;
            hoveringSkipButton = false;
            if (logicalMoved) {
                hidePromptOnLeave();
            }
            if (activeButtons != 0) {
                pointerArmed = false;
            }
            return PointerAction.NONE;
        }

        ScenePoint pt = mapped.orElseThrow();
        pointerInScene = true;
        pointerSceneX = pt.x();
        pointerSceneY = pt.y();
        hoveringSkipButton = backend.skipButtonBounds(promptKind).contains(pt.x(), pt.y());

        if (enteredWindowFromOutside || logicalMoved) {
            revealPrompt(INACTIVITY_AUTO_HIDE_SECONDS);
        }

        boolean freshPress = activeButtons != 0 && pointerArmed;
        if (activeButtons != 0) {
            pointerArmed = false;
        }
        if (!freshPress) {
            return PointerAction.NONE;
        }
        if (hoveringSkipButton && promptAlpha > 0.0) {
            return PointerAction.SKIP_CURRENT_PHASE;
        }
        if (promptPhase == PromptPhase.HIDDEN || promptPhase == PromptPhase.FADING_OUT) {
            revealPrompt(INACTIVITY_AUTO_HIDE_SECONDS);
        } else if (promptPhase == PromptPhase.HOLDING) {
            promptHoldRemaining = INACTIVITY_AUTO_HIDE_SECONDS;
        }
        return PointerAction.NONE;
    }

    void refreshHover(SkipPromptKind promptKind, CutsceneVisualBackend backend) {
        Objects.requireNonNull(backend, "backend");
        if (!pointerInWindow
                || lastViewportW <= 0
                || lastViewportH <= 0
                || !Double.isFinite(lastLogicalPointerX)
                || !Double.isFinite(lastLogicalPointerY)) {
            pointerInScene = false;
            hoveringSkipButton = false;
            return;
        }
        int fbW = lastFbW > 0 ? lastFbW : lastViewportW;
        int fbH = lastFbH > 0 ? lastFbH : lastViewportH;
        Optional<ScenePoint> mapped =
                projectPoint(lastLogicalPointerX, lastLogicalPointerY, lastViewportW, lastViewportH, fbW, fbH, backend);
        if (mapped.isEmpty()) {
            pointerInScene = false;
            hoveringSkipButton = false;
            return;
        }
        ScenePoint pt = mapped.orElseThrow();
        pointerInScene = true;
        pointerSceneX = pt.x();
        pointerSceneY = pt.y();
        hoveringSkipButton = backend.skipButtonBounds(promptKind).contains(pt.x(), pt.y());
    }

    private static Optional<ScenePoint> projectPoint(
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            int fbW,
            int fbH,
            CutsceneVisualBackend backend) {
        SceneViewport vp = backend.activeLogicalViewport(viewportW, viewportH, fbW, fbH);
        return vp.viewportToScene(logicalX, logicalY);
    }

    private void revealPrompt(double holdSeconds) {
        pendingHoldDuration = Math.max(pendingHoldDuration, holdSeconds);
        switch (promptPhase) {
            case HIDDEN, FADING_OUT -> {
                promptPhase = PromptPhase.FADING_IN;
                promptHoldRemaining = Math.max(holdSeconds, promptHoldRemaining);
            }
            case FADING_IN, HOLDING -> promptHoldRemaining = Math.max(holdSeconds, promptHoldRemaining);
        }
    }

    private void hidePromptOnLeave() {
        promptHoldRemaining = 0.0;
        if (promptPhase == PromptPhase.FADING_IN || promptPhase == PromptPhase.HOLDING) {
            promptPhase = PromptPhase.FADING_OUT;
        }
    }

    private void clearPointerTracking() {
        pointerInWindow = false;
        pointerInScene = false;
        hoveringSkipButton = false;
        lastLogicalPointerX = Double.NaN;
        lastLogicalPointerY = Double.NaN;
        motionAnchorLogicalX = Double.NaN;
        motionAnchorLogicalY = Double.NaN;
        lastViewportW = 0;
        lastViewportH = 0;
        lastFbW = 0;
        lastFbH = 0;
    }
}
