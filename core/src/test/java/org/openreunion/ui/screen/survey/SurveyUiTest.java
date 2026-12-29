package org.openreunion.ui.screen.survey;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots.StarMapBodyPlacement;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class SurveyUiTest {

    @Test
    @DisplayName(
            "SurveyScreenHotspots orders star-map bodies front-to-back, skips blank system tabs, and preserves toolbars")
    void verifiesSurveyToolbarsAndStarMapHitOrder() {
        assertThat(SurveyScreenHotspots.planetInfoToolbar(false, false, false, false, true))
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BODY_GALACTIC_MAP,
                        ToolbarCommand.PLANET_MAIN,
                        ToolbarCommand.COLONISATION));
        assertThat(SurveyScreenHotspots.starMapZoomedToolbar())
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.ZOOM_OUT));

        var placements = List.of(
                new StarMapBodyPlacement("amnesty.p5.m1", 20, 140, 104, 12, true, "Apollo"),
                new StarMapBodyPlacement("amnesty.p5", 19, 144, 108, 32, false, "New Earth"),
                new StarMapBodyPlacement("amnesty.p5.m2", 21, 148, 110, 12, false, "Moon 2"));
        assertThat(SurveyScreenHotspots.starMapHotspotsInHitOrder(placements, List.of()))
                .extracting(ScreenHotspot::logicalId)
                .containsExactly(21, 19, 20);

        // Non-blank system selector tabs precede reversed body placements while preserving row indices.
        var withTabs = SurveyScreenHotspots.starMapHotspotsInHitOrder(placements, List.of("SOL", "", "AMNESTY"));
        assertThat(withTabs).extracting(ScreenHotspot::logicalId).containsExactly(1, 3, 21, 19, 20);
        assertThat(withTabs.get(0).caption()).isEqualTo("SOL");
        assertThat(withTabs.get(1).caption()).isEqualTo("AMNESTY");
    }
}
