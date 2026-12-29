package org.openreunion.desktop.platform;

import org.openreunion.i18n.TextCatalogue;

/** Obtains a user-chosen directory path outside the render loop. */
@FunctionalInterface
public interface DirectoryChooser {
    /** Prompts for an existing directory using {@code title} and an optional starting directory hint. */
    DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory);

    /** Updates the localised {@link TextCatalogue} used for picker diagnostics. */
    default void setTextCatalogue(TextCatalogue textCatalogue) {}

    /** Cancels any active native chooser dialogue when the owning window closes. */
    default void cancelActive() {}
}
