package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Exercises fatal rendering and shutdown with a live desktop window and graphics context. */
class DesktopFailureSmokeTest {
    @Test
    @DisplayName("Injected render failure propagates unchanged after window disposal and logging shutdown")
    void injectedRenderFailureCleansUpAndStopsLogging() {
        var window = new FailingWindow();
        var previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        try {
            var failure = catchThrowable(() -> DesktopLauncher.launch(window));
            assertThat(failure).isSameAs(window.failure);
            assertThat(window.disposals).isEqualTo(1);
            assertThat(Thread.getDefaultUncaughtExceptionHandler()).isSameAs(previousHandler);
            var logging = (LoggerContext) LoggerFactory.getILoggerFactory();
            assertThat(logging.isStarted()).isFalse();
        } finally {
            SmokeTestHarness.resetStaticGdxState();
        }
    }

    private static final class FailingWindow extends DesktopLauncher.Window {
        private final RuntimeException failure = new IllegalStateException(
                "Injected desktop render failure", new IllegalArgumentException("Injected render cause"));
        private int disposals;

        @Override
        void draw() {
            super.draw();
            throw failure;
        }

        @Override
        public void dispose() {
            disposals++;
        }
    }
}
