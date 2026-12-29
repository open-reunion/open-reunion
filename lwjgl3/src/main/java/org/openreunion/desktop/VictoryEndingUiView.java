package org.openreunion.desktop;

import org.openreunion.i18n.TextCatalogue;

/**
 * Minimal UI-state contract consumed by {@link VictoryEndingPresentation} without coupling to {@link DesktopUiState}.
 */
interface VictoryEndingUiView {
    VictoryStage victoryStage();

    int victoryStageTick();

    int victoryAnimFrame();

    int victoryScrollLine();

    TextCatalogue textCatalogue();
}
