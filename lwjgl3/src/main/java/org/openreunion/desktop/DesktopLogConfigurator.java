package org.openreunion.desktop;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.Configurator;
import ch.qos.logback.core.spi.ContextAwareBase;

/**
 * Installs desktop Logback settings when SLF4J first initialises. Delegates to {@link DesktopLogging} and stops later
 * configurators, preventing default logging from writing to stdout.
 */
public final class DesktopLogConfigurator extends ContextAwareBase implements Configurator {
    @Override
    public ExecutionStatus configure(LoggerContext context) {
        DesktopLogging.configure(context);
        return ExecutionStatus.DO_NOT_INVOKE_NEXT_IF_ANY;
    }
}
