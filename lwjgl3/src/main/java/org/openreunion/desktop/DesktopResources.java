package org.openreunion.desktop;

import com.badlogic.gdx.utils.Disposable;

/**
 * Disposes desktop resources in order, even if some releases fail. Supports partially created resource sets. The caller
 * must use a thread allowed to dispose the graphics resources.
 */
final class DesktopResources {
    private DesktopResources() {}

    /**
     * Disposes each non-null entry in supplied order. Rethrows the first runtime exception or error, attaching later
     * failures as suppressed evidence unless identical to the primary. Null entries support partial initialisation;
     * repeated resource references are not deduplicated, so callers must clear their owned fields to prevent repeated
     * disposal.
     */
    static void dispose(Disposable... resources) {
        Throwable failure = null;
        for (var resource : resources) {
            if (resource == null) {
                continue;
            }
            try {
                resource.dispose();
            } catch (RuntimeException | Error current) {
                if (failure == null) {
                    failure = current;
                } else if (failure != current) {
                    failure.addSuppressed(current);
                }
            }
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }
}
