package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.zip.Deflater;
import org.lwjgl.glfw.GLFW;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Multi-frame GLFW smoke driver enforcing at most one input gesture per rendered frame, post-render
 * {@code glReadPixels} validation across every physical backbuffer pixel, and dual {@code 320x200} + native Wayland PNG
 * capture.
 */
final class SmokeStepRunner {
    private static final int COMBAT_PRESENTATION_TICKS_PER_FRAME = 9;
    private static final int COMBAT_BATCH_TICKS_PER_FRAME = 40;

    @FunctionalInterface
    interface CursorLocator {
        double[] locate(DesktopApplication app, int lw, int lh);
    }

    @FunctionalInterface
    interface PreFrameAction {
        void run(DesktopApplication app, int lw, int lh);
    }

    @FunctionalInterface
    interface PostFrameCheck {
        void verify(DesktopApplication app, int lw, int lh, int fbw, int fbh) throws IOException;
    }

    @FunctionalInterface
    interface WaitCondition {
        boolean isSatisfied(DesktopApplication app);
    }

    @FunctionalInterface
    private interface WaitTimeoutMessage {
        String describe(DesktopApplication app, int framesWaited);
    }

    private record Step(
            String label,
            CursorLocator cursor,
            Set<Integer> heldKeys,
            Set<Integer> pressedKeys,
            Set<Integer> buttons,
            Character typedChar,
            PreFrameAction preAction,
            PostFrameCheck postCheck,
            WaitCondition waitUntil,
            int maxWaitFrames,
            WaitTimeoutMessage timeoutMessage) {}

    private final Deque<Step> queue = new ArrayDeque<>();
    private final Path captureDir;
    private String lastBackend = "unknown";
    private int lastLogicalW;
    private int lastLogicalH;
    private int lastFbW;
    private int lastFbH;
    private boolean frameVerified;
    private byte[] verifyRowBuffer = new byte[0];

    SmokeStepRunner(Path captureDir) throws IOException {
        this.captureDir = captureDir;
        if (captureDir != null) {
            Files.createDirectories(captureDir);
        }
    }

    static Path readPathProperty(String propertyName) {
        String value = System.getProperty(propertyName);
        if (value == null || value.isBlank()) {
            return null;
        }
        return Path.of(value.trim());
    }

    static long readSmokeSeed() {
        String value = System.getProperty("openreunion.smokeSeed");
        if (value == null || value.isBlank()) {
            return 1001L;
        }
        String trimmed = value.trim();
        long parsed;
        try {
            parsed = Long.parseLong(trimmed);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "openreunion.smokeSeed must be an unsigned 32-bit integer, got '" + value + "'", ex);
        }
        if ((parsed & ~0xFFFF_FFFFL) != 0L) {
            throw new IllegalArgumentException(
                    "openreunion.smokeSeed must fit within unsigned 32-bit range [0..4294967295], got " + parsed);
        }
        return parsed;
    }

    static CursorLocator scenePoint(int sx, int sy) {
        return (_, lw, lh) -> {
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    static CursorLocator activeScenePoint(int sx, int sy) {
        return (app, lw, lh) -> {
            int sw = app.presenter().activeWidth();
            int sh = app.presenter().activeHeight();
            var vp = OriginalCanvasPresenter.logicalViewport(sw, sh, lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    static CursorLocator logicalPoint(double lx, double ly) {
        return (_, _, _) -> new double[] {lx, ly};
    }

    void addIdleFrame(String label, PostFrameCheck postCheck) {
        queue.addLast(new Step(label, null, Set.of(), Set.of(), Set.of(), null, null, postCheck, null, 1, null));
    }

    void addPreAndRender(String label, PreFrameAction preAction, PostFrameCheck postCheck) {
        queue.addLast(new Step(label, null, Set.of(), Set.of(), Set.of(), null, preAction, postCheck, null, 1, null));
    }

    void addMove(String label, CursorLocator cursor, PostFrameCheck postCheck) {
        queue.addLast(new Step(label, cursor, Set.of(), Set.of(), Set.of(), null, null, postCheck, null, 1, null));
    }

    void addPress(String label, CursorLocator cursor, int button, boolean shiftHeld, PostFrameCheck postCheck) {
        Set<Integer> held = shiftHeld ? Set.of(Input.Keys.SHIFT_LEFT) : Set.of();
        queue.addLast(new Step(label, cursor, held, Set.of(), Set.of(button), null, null, postCheck, null, 1, null));
    }

    void addRelease(String label, CursorLocator cursor, boolean shiftHeld, PostFrameCheck postCheck) {
        Set<Integer> held = shiftHeld ? Set.of(Input.Keys.SHIFT_LEFT) : Set.of();
        queue.addLast(new Step(label, cursor, held, Set.of(), Set.of(), null, null, postCheck, null, 1, null));
    }

    /** Queues Move/Release -> Press -> Release across 3 separate render() frames. */
    void addClick(String label, CursorLocator cursor, int button, boolean shiftHeld, PostFrameCheck postCheck) {
        addRelease(label + ":arm", cursor, shiftHeld, null);
        addPress(label + ":press", cursor, button, shiftHeld, postCheck);
        addRelease(label + ":release", cursor, false, null);
    }

    void addKeyJustPressed(String label, int keyCode, boolean shiftHeld, PostFrameCheck postCheck) {
        Set<Integer> held = shiftHeld ? Set.of(keyCode, Input.Keys.SHIFT_LEFT) : Set.of(keyCode);
        queue.addLast(new Step(label, null, held, Set.of(keyCode), Set.of(), null, null, postCheck, null, 1, null));
    }

    void addKeyHeld(String label, int keyCode, boolean shiftHeld, PostFrameCheck postCheck) {
        Set<Integer> held = shiftHeld ? Set.of(keyCode, Input.Keys.SHIFT_LEFT) : Set.of(keyCode);
        queue.addLast(new Step(label, null, held, Set.of(), Set.of(), null, null, postCheck, null, 1, null));
    }

    void addTypedChar(String label, char ch, PostFrameCheck postCheck) {
        queue.addLast(new Step(label, null, Set.of(), Set.of(), Set.of(), ch, null, postCheck, null, 1, null));
    }

    void addWaitUntil(String label, int maxFrames, WaitCondition condition, PostFrameCheck postCheck) {
        addWaitUntil(label, maxFrames, null, condition, postCheck);
    }

    void addWaitUntil(
            String label, int maxFrames, PreFrameAction preAction, WaitCondition condition, PostFrameCheck postCheck) {
        addWaitUntil(label, maxFrames, preAction, condition, postCheck, null);
    }

    private void addWaitUntil(
            String label,
            int maxFrames,
            PreFrameAction preAction,
            WaitCondition condition,
            PostFrameCheck postCheck,
            WaitTimeoutMessage timeoutMessage) {
        queue.addLast(new Step(
                label,
                null,
                Set.of(),
                Set.of(),
                Set.of(),
                null,
                preAction,
                postCheck,
                condition,
                maxFrames,
                timeoutMessage));
    }

    /**
     * Waits for {@link NavigationScreen#GROUND_COMBAT_RESULT} while accelerating unpaused ground combat inside a
     * {@code maxTicks} budget. Each waiting frame runs up to {@code COMBAT_PRESENTATION_TICKS_PER_FRAME} presentation
     * ticks via {@link DesktopApplication#stepAnimationFrameForTesting()}, dispatches a single batched
     * {@link GameCommand.StepGroundCombat} for up to {@code COMBAT_BATCH_TICKS_PER_FRAME} additional ticks if combat
     * remains active, and then lets the normal rendered frame and full backbuffer verification execute.
     *
     * <p>This intentionally samples rendered combat frames at 1-in-50 density (callers that need live portrait
     * advancement or frame checks should run a short live wait before calling this helper). To fail promptly when
     * combat remains paused or modal-blocked, the frame cap is {@code Math.ceilDiv(maxTicks, 50)}. When combat settles
     * mid-batch, the accounting credits the requested batch size rather than exact rounds stepped. On defeat, settling
     * inside {@code preAction} causes {@code groundLossAnimTick} to advance to {@code 1} during the following
     * {@code draw()} frame instead of remaining {@code 0}.
     */
    void addWaitForGroundCombatResult(String label, int maxTicks, PostFrameCheck postCheck) {
        addWaitForCombatResult(
                label,
                maxTicks,
                NavigationScreen.GROUND_COMBAT_RESULT,
                SmokeStepRunner::isSteppableGroundCombat,
                "StepGroundCombat",
                GameCommand.StepGroundCombat::new,
                true,
                postCheck);
    }

    /**
     * Waits for {@link NavigationScreen#SPACE_COMBAT_RESULT} while accelerating active space combat inside a
     * {@code maxTicks} budget. Each waiting frame runs up to {@code COMBAT_PRESENTATION_TICKS_PER_FRAME} presentation
     * ticks via {@link DesktopApplication#stepAnimationFrameForTesting()} (exercising {@code SpaceCombatCinemaPlayer}),
     * dispatches a single batched {@link GameCommand.StepSpaceCombat} for up to {@code COMBAT_BATCH_TICKS_PER_FRAME}
     * additional ticks if combat remains active, and then lets the normal rendered frame and full backbuffer
     * verification execute.
     *
     * <p>This intentionally samples rendered combat frames at 1-in-50 density (callers that need live weapon cinema or
     * frame checks should run a short live wait before calling this helper). To fail promptly when combat remains
     * modal-blocked or inactive, the frame cap is {@code Math.ceilDiv(maxTicks, 50)}. When combat settles mid-batch,
     * the accounting credits the requested batch size rather than exact rounds stepped.
     */
    void addWaitForSpaceCombatResult(String label, int maxTicks, PostFrameCheck postCheck) {
        addWaitForCombatResult(
                label,
                maxTicks,
                NavigationScreen.SPACE_COMBAT_RESULT,
                SmokeStepRunner::isSteppableSpaceCombat,
                "StepSpaceCombat",
                GameCommand.StepSpaceCombat::new,
                false,
                postCheck);
    }

    private void addWaitForCombatResult(
            String label,
            int maxTicks,
            NavigationScreen resultScreen,
            Predicate<DesktopApplication> steppable,
            String batchCommandName,
            IntFunction<GameCommand> batchCommandFactory,
            boolean includePausedDiagnostic,
            PostFrameCheck postCheck) {
        Objects.requireNonNull(label, "label");
        if (maxTicks <= 0) {
            throw new IllegalArgumentException("maxTicks must be positive, got " + maxTicks);
        }
        int ticksPerFrame = COMBAT_PRESENTATION_TICKS_PER_FRAME + COMBAT_BATCH_TICKS_PER_FRAME + 1;
        int maxWaitFrames = Math.ceilDiv(maxTicks, ticksPerFrame);
        int[] remainingTicks = {maxTicks};
        int[] ticksExecuted = {0};
        PreFrameAction preAction = (app, _, _) -> {
            int preBudget = Math.max(0, remainingTicks[0] - 1);
            int presentationRan = 0;
            int presentationLimit = Math.min(COMBAT_PRESENTATION_TICKS_PER_FRAME, preBudget);
            while (presentationRan < presentationLimit && steppable.test(app)) {
                app.stepAnimationFrameForTesting();
                presentationRan++;
            }
            int batchRan = 0;
            int batchBudget = Math.min(COMBAT_BATCH_TICKS_PER_FRAME, preBudget - presentationRan);
            if (batchBudget > 0 && steppable.test(app)) {
                var out = app.session()
                        .gateway()
                        .submit(CommandEnvelope.of(
                                app.session().sessionId(),
                                CommandSource.HEADLESS,
                                batchCommandFactory.apply(batchBudget)));
                require(
                        out.status() == CommandStatus.APPLIED,
                        "Expected APPLIED for "
                                + batchCommandName
                                + "("
                                + batchBudget
                                + ") on "
                                + label
                                + ", got "
                                + out.status()
                                + ": "
                                + out.detail());
                batchRan = batchBudget;
            }
            int frameTicks = presentationRan + batchRan + 1;
            ticksExecuted[0] += frameTicks;
            remainingTicks[0] = Math.max(0, remainingTicks[0] - frameTicks);
        };
        WaitTimeoutMessage timeoutMessage = (app, framesWaited) -> {
            SessionProjection projection = app.session().projection();
            boolean blockingModal = DesktopModalRenderer.hasBlockingModal(app.uiState(), projection);
            StringBuilder message = new StringBuilder();
            message.append("Timed out waiting on step: ")
                    .append(label)
                    .append(" (frames=")
                    .append(framesWaited)
                    .append('/')
                    .append(maxWaitFrames)
                    .append(", ticks=")
                    .append(ticksExecuted[0])
                    .append('/')
                    .append(maxTicks)
                    .append(", screen=")
                    .append(projection.activeScreen());
            if (includePausedDiagnostic) {
                boolean encounterActive = projection.campaign() instanceof CampaignView.Active active
                        && active.economy().groundCombat().pendingEncounter().active();
                boolean paused = projection.campaign() instanceof CampaignView.Active active
                        && active.economy().groundCombat().pendingEncounter().paused();
                message.append(", encounterActive=").append(encounterActive);
                message.append(", paused=").append(paused);
            } else {
                boolean encounterActive = projection.campaign() instanceof CampaignView.Active active
                        && active.economy().spaceCombat().pendingEncounter().active();
                message.append(", encounterActive=").append(encounterActive);
            }
            message.append(", openingIntro=")
                    .append(app.isOpeningIntroActive())
                    .append(", blockingModal=")
                    .append(blockingModal)
                    .append(')');
            return message.toString();
        };
        addWaitUntil(
                label,
                maxWaitFrames,
                preAction,
                a -> a.session().projection().activeScreen() == resultScreen,
                postCheck,
                timeoutMessage);
    }

    private static boolean isSteppableGroundCombat(DesktopApplication app) {
        SessionProjection projection = app.session().projection();
        return !app.isOpeningIntroActive()
                && projection.activeScreen() == NavigationScreen.GROUND_COMBAT
                && !DesktopModalRenderer.hasBlockingModal(app.uiState(), projection)
                && projection.campaign() instanceof CampaignView.Active active
                && active.economy().groundCombat().pendingEncounter().active()
                && !active.economy().groundCombat().pendingEncounter().paused();
    }

    private static boolean isSteppableSpaceCombat(DesktopApplication app) {
        SessionProjection projection = app.session().projection();
        return !app.isOpeningIntroActive()
                && projection.activeScreen() == NavigationScreen.SPACE_COMBAT
                && !DesktopModalRenderer.hasBlockingModal(app.uiState(), projection)
                && projection.campaign() instanceof CampaignView.Active active
                && active.economy().spaceCombat().pendingEncounter().active();
    }

    String summarySuffix() {
        return String.format(
                "backend=%s logical=%dx%d framebuffer=%dx%d",
                lastBackend, lastLogicalW, lastLogicalH, lastFbW, lastFbH);
    }

    void run(DesktopApplication app, WindowPreferencesFactory windowPrefs) {
        try {
            DesktopLauncher.launch(
                    new DesktopLauncher.Window() {
                        private int waitCounter;

                        @Override
                        public void create() {
                            app.useFixedStepClockForSmoke();
                            app.create();
                            app.presenter().setScalingMode(ScalingMode.NEAREST);
                            app.settingsOverlayForTesting().syncActiveMode(ScalingMode.NEAREST);
                            app.setSmokeCursorPosition(Gdx.graphics.getWidth() * 0.5, Gdx.graphics.getHeight() * 0.5);
                        }

                        @Override
                        public void resize(int width, int height) {
                            app.resize(width, height);
                        }

                        @Override
                        void draw() {
                            Step current = queue.peekFirst();
                            if (current == null) {
                                Gdx.app.exit();
                                return;
                            }
                            frameVerified = false;
                            int lw = Gdx.graphics.getWidth();
                            int lh = Gdx.graphics.getHeight();
                            int fbw = Gdx.graphics.getBackBufferWidth();
                            int fbh = Gdx.graphics.getBackBufferHeight();
                            lastLogicalW = lw;
                            lastLogicalH = lh;
                            lastFbW = fbw;
                            lastFbH = fbh;
                            lastBackend = describeGlfwPlatform(GLFW.glfwGetPlatform());

                            if (current.preAction() != null) {
                                current.preAction().run(app, lw, lh);
                            }
                            if (current.cursor() != null) {
                                double[] pt = current.cursor().locate(app, lw, lh);
                                app.setSmokeCursorPosition(pt[0], pt[1]);
                            }
                            if (current.typedChar() != null) {
                                app.processKeyTyped(current.typedChar());
                            }

                            Input nativeInput = Gdx.input;
                            Gdx.input = (Input) Proxy.newProxyInstance(
                                    Input.class.getClassLoader(),
                                    new Class<?>[] {Input.class},
                                    (_, method, args) -> switch (method.getName()) {
                                        case "isKeyPressed" ->
                                            current.heldKeys().contains((int) args[0])
                                                    || ((int) args[0] == Input.Keys.ANY_KEY
                                                            && !current.heldKeys()
                                                                    .isEmpty());
                                        case "isKeyJustPressed" ->
                                            current.pressedKeys().contains((int) args[0]);
                                        case "isButtonPressed" ->
                                            current.buttons().contains((int) args[0]);
                                        default -> method.invoke(nativeInput, args);
                                    });
                            try {
                                app.draw();
                            } finally {
                                Gdx.input = nativeInput;
                            }

                            int glErr = Gdx.gl.glGetError();
                            require(
                                    glErr == GL20.GL_NO_ERROR,
                                    "Unexpected OpenGL error on " + current.label() + ": " + glErr);

                            try {
                                if (current.waitUntil() != null) {
                                    if (current.waitUntil().isSatisfied(app)) {
                                        waitCounter = 0;
                                        queue.pollFirst();
                                        if (current.postCheck() != null) {
                                            current.postCheck().verify(app, lw, lh, fbw, fbh);
                                        }
                                        verifyFrameIfOriginal(app, fbw, fbh);
                                    } else {
                                        waitCounter++;
                                        if (waitCounter >= current.maxWaitFrames()) {
                                            String message = current.timeoutMessage() != null
                                                    ? current.timeoutMessage().describe(app, waitCounter)
                                                    : "Timed out waiting on step: " + current.label();
                                            throw new AssertionError(message);
                                        }
                                        verifyFrameIfOriginal(app, fbw, fbh);
                                    }
                                } else {
                                    queue.pollFirst();
                                    if (current.postCheck() != null) {
                                        current.postCheck().verify(app, lw, lh, fbw, fbh);
                                    }
                                    verifyFrameIfOriginal(app, fbw, fbh);
                                }
                            } catch (Throwable ex) {
                                if (ex instanceof RuntimeException re) {
                                    throw re;
                                }
                                if (ex instanceof Error err) {
                                    throw err;
                                }
                                throw new RuntimeException(ex);
                            }
                        }

                        @Override
                        public void dispose() {
                            app.clearSmokeCursorPosition();
                            app.dispose();
                        }
                    },
                    windowPrefs.get());
        } finally {
            SmokeTestHarness.resetStaticGdxState();
        }
    }

    @FunctionalInterface
    interface WindowPreferencesFactory {
        WindowPreferences get();
    }

    /**
     * Reads back the canonical {@code 320x200} surface and full physical backbuffer, verifies {@code maxChannelDiff ==
     * 0} nearest-neighbour reconstruction across all {@code fbw * fbh} pixels (allowing a single crossed-edge adjacent
     * texel only when a pixel centre lies within {@code 1e-4} of an exact integer texel boundary to account for GPU
     * {@code float32} vs CPU {@code double} {@code floor(...)} tie-breaking) plus opaque black letterbox margins, and
     * optionally captures dual PNGs.
     */
    void verifyAndCaptureOriginalFrame(DesktopApplication app, int fbw, int fbh, boolean sharedChrome, String stem)
            throws IOException {
        frameVerified = true;
        int sceneW = app.presenter().activeWidth();
        int sceneH = app.presenter().activeHeight();
        byte[] canonicalRgba = app.presenter().rgbaBytesCopy();
        require(fbw > 0 && fbh > 0, "Expected positive framebuffer dimensions on " + stem + ": " + fbw + "x" + fbh);
        long expectedCanonicalBytes = (long) sceneW * sceneH * 4L;
        require(
                canonicalRgba.length >= expectedCanonicalBytes,
                "Truncated canonical surface buffer on "
                        + stem
                        + ": length="
                        + canonicalRgba.length
                        + " expected="
                        + expectedCanonicalBytes);
        Pixmap raw = Pixmap.createFromFrameBuffer(0, 0, fbw, fbh);
        try {
            require(
                    raw.getFormat() == Pixmap.Format.RGBA8888 && raw.getWidth() == fbw && raw.getHeight() == fbh,
                    "Unexpected framebuffer pixmap format/size on "
                            + stem
                            + ": "
                            + raw.getFormat()
                            + " "
                            + raw.getWidth()
                            + "x"
                            + raw.getHeight());
            long expectedBytes = (long) fbw * fbh * 4L;
            ByteBuffer rawPixels = raw.getPixels().duplicate();
            rawPixels.clear();
            require(
                    expectedBytes <= Integer.MAX_VALUE && rawPixels.remaining() >= expectedBytes,
                    "Truncated framebuffer readback on "
                            + stem
                            + ": remaining="
                            + rawPixels.remaining()
                            + " expected="
                            + expectedBytes);

            int rowStride = Math.multiplyExact(fbw, 4);
            if (verifyRowBuffer.length < rowStride) {
                verifyRowBuffer = new byte[rowStride];
            }
            byte[] rowBytes = verifyRowBuffer;

            SceneViewport vp = OriginalCanvasPresenter.physicalViewport(sceneW, sceneH, fbw, fbh);
            boolean positiveExtent = vp.hasPositiveExtent();
            double offsetX = vp.offsetX();
            double offsetY = vp.offsetY();
            double scaledW = vp.scaledWidth();
            double scaledH = vp.scaledHeight();
            double scaleX = vp.scaleX();
            double scaleY = vp.scaleY();
            int[] mappedX = new int[fbw];
            for (int px = 0; px < fbw; px++) {
                mappedX[px] = mapAxisCoordinate(px + 0.5, positiveExtent, offsetX, scaledW, scaleX, sceneW);
            }

            int maxDiff = 0;
            int mismatched = 0;
            int nonBlackBars = 0;
            for (int rawY = 0; rawY < fbh; rawY++) {
                rawPixels.get(rowBytes, 0, rowStride);
                int py = fbh - 1 - rawY;
                int cy = mapAxisCoordinate(py + 0.5, positiveExtent, offsetY, scaledH, scaleY, sceneH);
                if (cy < 0) {
                    for (int px = 0; px < fbw; px++) {
                        int pOff = px * 4;
                        if (rowBytes[pOff] != 0
                                || rowBytes[pOff + 1] != 0
                                || rowBytes[pOff + 2] != 0
                                || rowBytes[pOff + 3] != (byte) 0xFF) {
                            nonBlackBars++;
                        }
                    }
                    continue;
                }
                int canonicalRowBase = cy * sceneW * 4;
                for (int px = 0; px < fbw; px++) {
                    int cx = mappedX[px];
                    int pOff = px * 4;
                    if (cx < 0) {
                        if (rowBytes[pOff] != 0
                                || rowBytes[pOff + 1] != 0
                                || rowBytes[pOff + 2] != 0
                                || rowBytes[pOff + 3] != (byte) 0xFF) {
                            nonBlackBars++;
                        }
                        continue;
                    }
                    int cOff = canonicalRowBase + (cx * 4);
                    if (rowBytes[pOff] == canonicalRgba[cOff]
                            && rowBytes[pOff + 1] == canonicalRgba[cOff + 1]
                            && rowBytes[pOff + 2] == canonicalRgba[cOff + 2]
                            && rowBytes[pOff + 3] == canonicalRgba[cOff + 3]) {
                        continue;
                    }
                    int ar = rowBytes[pOff] & 0xFF;
                    int ag = rowBytes[pOff + 1] & 0xFF;
                    int ab = rowBytes[pOff + 2] & 0xFF;
                    int aa = rowBytes[pOff + 3] & 0xFF;
                    int d = channelDiff(canonicalRgba, sceneW, cx, cy, ar, ag, ab, aa);
                    if (d > 0
                            && matchesIntegerBoundaryTexel(
                                    canonicalRgba, sceneW, sceneH, vp, px, py, cx, cy, ar, ag, ab, aa)) {
                        d = 0;
                    }
                    if (d > 0) {
                        maxDiff = Math.max(maxDiff, d);
                        mismatched++;
                    }
                }
            }
            require(
                    nonBlackBars == 0,
                    "Expected opaque black (0,0,0,255) letterbox margins on " + stem + ", bad pixels=" + nonBlackBars);
            require(
                    mismatched == 0 && maxDiff == 0,
                    "Backbuffer-to-" + sceneW + "x" + sceneH + " GL_NEAREST mismatch on "
                            + stem
                            + ": mismatched="
                            + mismatched
                            + " maxChannelDiff="
                            + maxDiff);

            if (sharedChrome) {
                int chromeEnergy = countNonBlackPixels(canonicalRgba, 0, 0, 320, 49);
                int sceneEnergy = countNonBlackPixels(canonicalRgba, 0, 49, 320, 151);
                require(chromeEnergy > 500, "Zero/low top-chrome energy on " + stem + ": " + chromeEnergy);
                require(sceneEnergy > 500, "Zero/low scene-band energy on " + stem + ": " + sceneEnergy);
            }

            if (captureDir != null && stem != null) {
                Pixmap topDown = flipBackbufferTopDown(raw, fbw, fbh);
                try {
                    writePng(captureDir.resolve(stem + "-" + fbw + "x" + fbh + ".png"), topDown);
                } finally {
                    DesktopResources.dispose(topDown);
                }
                Pixmap canonicalPixmap = new Pixmap(sceneW, sceneH, Pixmap.Format.RGBA8888);
                try {
                    ByteBuffer buf = canonicalPixmap.getPixels();
                    buf.clear();
                    buf.put(canonicalRgba);
                    buf.flip();
                    String canonicalSuffix = sceneW == Mode12Canvas.WIDTH ? "-640x480.png" : "-320x200.png";
                    writePng(captureDir.resolve(stem + canonicalSuffix), canonicalPixmap);
                } finally {
                    DesktopResources.dispose(canonicalPixmap);
                }
            }
        } finally {
            DesktopResources.dispose(raw);
        }
    }

    void capturePreCampaignFrame(int fbw, int fbh, String stem) {
        if (captureDir == null || stem == null) {
            return;
        }
        Pixmap captured = captureBackbufferTopDown(fbw, fbh);
        try {
            writePng(captureDir.resolve(stem + "-" + fbw + "x" + fbh + ".png"), captured);
        } finally {
            DesktopResources.dispose(captured);
        }
    }

    private void verifyFrameIfOriginal(DesktopApplication app, int fbw, int fbh) throws IOException {
        if (frameVerified || fbw <= 0 || fbh <= 0 || app.isSettingsOverlayOpen()) {
            return;
        }
        NavigationScreen screen = app.session().projection().activeScreen();
        if (screen == NavigationScreen.EXITED
                || screen == NavigationScreen.MEDIA_BOOTSTRAP
                || screen == NavigationScreen.NEW_GAME_SETUP) {
            return;
        }
        boolean sharedChrome = !app.isOpeningIntroActive()
                && screen != NavigationScreen.ENTRY_MENU
                && screen != NavigationScreen.HERO_SELECTION
                && screen != NavigationScreen.DEFEAT_ENDING
                && screen != NavigationScreen.VICTORY_ENDING
                && !(screen == NavigationScreen.COMMAND_ROOM && app.uiState().heroConfirmationSplash() != null);
        verifyAndCaptureOriginalFrame(app, fbw, fbh, sharedChrome, null);
    }

    private static int channelDiff(byte[] rgba, int sceneW, int cx, int cy, int ar, int ag, int ab, int aa) {
        int off = ((cy * sceneW) + cx) * 4;
        int er = rgba[off] & 0xFF;
        int eg = rgba[off + 1] & 0xFF;
        int eb = rgba[off + 2] & 0xFF;
        int ea = rgba[off + 3] & 0xFF;
        return Math.max(Math.max(Math.abs(ar - er), Math.abs(ag - eg)), Math.max(Math.abs(ab - eb), Math.abs(aa - ea)));
    }

    private static boolean matchesIntegerBoundaryTexel(
            byte[] rgba,
            int sceneW,
            int sceneH,
            SceneViewport vp,
            int px,
            int py,
            int cx,
            int cy,
            int ar,
            int ag,
            int ab,
            int aa) {
        double sx = (px + 0.5 - vp.offsetX()) / vp.scaleX();
        double sy = (py + 0.5 - vp.offsetY()) / vp.scaleY();
        boolean nearX = Math.abs(sx - Math.rint(sx)) < 1e-4;
        boolean nearY = Math.abs(sy - Math.rint(sy)) < 1e-4;
        if (!nearX && !nearY) {
            return false;
        }
        int altX = Math.clamp(sx >= Math.rint(sx) ? cx - 1 : cx + 1, 0, sceneW - 1);
        int altY = Math.clamp(sy >= Math.rint(sy) ? cy - 1 : cy + 1, 0, sceneH - 1);
        if (nearX && altX != cx && channelDiff(rgba, sceneW, altX, cy, ar, ag, ab, aa) == 0) {
            return true;
        }
        if (nearY && altY != cy && channelDiff(rgba, sceneW, cx, altY, ar, ag, ab, aa) == 0) {
            return true;
        }
        return nearX && nearY && altX != cx && altY != cy && channelDiff(rgba, sceneW, altX, altY, ar, ag, ab, aa) == 0;
    }

    private static int countNonBlackPixels(byte[] rgba, int x0, int y0, int w, int h) {
        int count = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int off = (((y0 + dy) * IndexedCanvas.WIDTH) + (x0 + dx)) * 4;
                if ((rgba[off] & 0xFF) != 0 || (rgba[off + 1] & 0xFF) != 0 || (rgba[off + 2] & 0xFF) != 0) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int mapAxisCoordinate(
            double viewportCoord, boolean positiveExtent, double offset, double scaledSpan, double scale, int limit) {
        if (!positiveExtent || viewportCoord < offset || viewportCoord >= offset + scaledSpan) {
            return -1;
        }
        double sceneCoord = (viewportCoord - offset) / scale;
        if (sceneCoord < 0.0 || sceneCoord >= limit) {
            return -1;
        }
        return (int) Math.floor(sceneCoord);
    }

    private static Pixmap flipBackbufferTopDown(Pixmap raw, int fbw, int fbh) {
        Pixmap topDown = new Pixmap(fbw, fbh, Pixmap.Format.RGBA8888);
        try {
            topDown.setBlending(Pixmap.Blending.None);
            for (int y = 0; y < fbh; y++) {
                topDown.drawPixmap(raw, 0, y, 0, fbh - 1 - y, fbw, 1);
            }
            return topDown;
        } catch (RuntimeException | Error ex) {
            DesktopResources.dispose(topDown);
            throw ex;
        }
    }

    private static Pixmap captureBackbufferTopDown(int fbw, int fbh) {
        Pixmap raw = Pixmap.createFromFrameBuffer(0, 0, fbw, fbh);
        try {
            return flipBackbufferTopDown(raw, fbw, fbh);
        } finally {
            DesktopResources.dispose(raw);
        }
    }

    private static void writePng(Path target, Pixmap pixmap) {
        PixmapIO.writePNG(Gdx.files.absolute(target.toString()), pixmap, Deflater.DEFAULT_COMPRESSION, false);
    }

    private static String describeGlfwPlatform(int platform) {
        return switch (platform) {
            case GLFW.GLFW_PLATFORM_WAYLAND -> "Wayland";
            case GLFW.GLFW_PLATFORM_X11 -> "X11";
            default -> "0x" + Integer.toHexString(platform);
        };
    }

    /** Let the alert uncover edge artwork before comparing it with the original pixels. */
    static void finishAlertFlash(DesktopApplication app) {
        for (int tick = 0; tick < 244 && app.uiState().alertFlashStep() >= 0; tick++) {
            app.stepAnimationFrameForTesting();
        }
        require(app.uiState().alertFlashStep() < 0, "Notification pulse did not finish");
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
