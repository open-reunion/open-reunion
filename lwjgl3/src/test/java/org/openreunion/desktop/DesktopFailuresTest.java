package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DesktopFailuresTest {
    @Test
    @DisplayName("Fatal cleanup and exit failures remain suppressed on the original exception, with one report")
    void fatalFailurePreservesCausalityAndDoesNotReenter() {
        var reports = new ArrayList<Throwable>();
        var handler = new DesktopFailures((_, failure) -> reports.add(failure));
        var original = new IllegalStateException("render", new IOExceptionCause());
        var cleanup = new IllegalArgumentException("dispose");
        var exit = new IllegalStateException("exit");
        var attempts = new AtomicInteger();
        handler.fail(
                "render",
                original,
                () -> {
                    handler.fail("reentrant", original, attempts::incrementAndGet, attempts::incrementAndGet);
                    throw cleanup;
                },
                () -> {
                    throw exit;
                });
        handler.fail("second callback", original, attempts::incrementAndGet, attempts::incrementAndGet);
        assertThat(reports).containsExactly(original);
        assertThat(original.getCause()).isInstanceOf(IOExceptionCause.class);
        assertThat(original.getSuppressed()).containsExactly(cleanup, exit);
        assertThat(attempts).hasValue(0);
    }

    @Test
    @DisplayName("Resource disposal attempts later releases after an earlier failure and preserves their order")
    void disposalAttemptsEveryResourceAndIsNotMasked() {
        var first = new IllegalStateException("texture");
        var second = new IllegalArgumentException("font");
        var released = new ArrayList<String>();
        var thrown = catchThrowable(() -> DesktopResources.dispose(
                () -> {
                    released.add("texture");
                    throw first;
                },
                () -> {
                    released.add("font");
                    throw second;
                },
                () -> released.add("batch")));
        assertThat(thrown).isSameAs(first);
        assertThat(thrown.getSuppressed()).containsExactly(second);
        assertThat(released).containsExactly("texture", "font", "batch");
    }

    private static final class IOExceptionCause extends IOException {}
}
