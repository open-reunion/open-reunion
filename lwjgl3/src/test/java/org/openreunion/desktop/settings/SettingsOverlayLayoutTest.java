package org.openreunion.desktop.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openreunion.desktop.scaling.ScalingCategory;

class SettingsOverlayLayoutTest {

    @Test
    @DisplayName(
            "1000x700 reference layout fits 8 Experimental rows with 192px top chrome clearance and 180px side margins")
    void referenceLayoutLeavesUnobstructedChromeAndMargins() {
        var layout = SettingsOverlayLayout.compute(1000, 700, 8);
        OverlayRect panel = layout.panel();

        assertThat(panel.width()).isEqualTo(640.0f);
        assertThat(panel.height()).isEqualTo(416.0f);
        assertThat(panel.x()).isEqualTo(180.0f);
        // 320x200 scales 3.125x at offsetY=37.5 -> top 49 chrome rows end at 37.5 + 49*3.125 = 190.625 px.
        assertThat(panel.y()).isGreaterThanOrEqualTo(191.0f);
        assertThat(1000.0f - (panel.x() + panel.width())).isEqualTo(180.0f);
        assertThat(700.0f - (panel.y() + panel.height())).isGreaterThanOrEqualTo(90.0f);

        assertThat(layout.topTabs()).hasSize(SettingsTab.values().length);
        assertThat(SettingsTab.values())
                .containsExactly(SettingsTab.GAMEPLAY, SettingsTab.GRAPHICS, SettingsTab.AUDIO, SettingsTab.LANGUAGE);
        for (int i = 1; i < layout.topTabs().size(); i++) {
            assertThat(layout.topTabs()
                            .get(i - 1)
                            .bounds()
                            .intersects(layout.topTabs().get(i).bounds()))
                    .isFalse();
        }
        assertThat(layout.subTabs()).hasSize(ScalingCategory.values().length);
        assertThat(layout.rows()).hasSize(8);

        float footerH = (panel.y() + panel.height()) - layout.footerLineY();
        assertThat(footerH).isGreaterThanOrEqualTo(48.0f);
        assertThat(layout.closeButton().y() - layout.footerLineY()).isGreaterThanOrEqualTo(10.0f);
        assertThat((panel.y() + panel.height())
                        - (layout.closeButton().y() + layout.closeButton().height()))
                .isGreaterThanOrEqualTo(10.0f);

        // All interactive regions stay strictly inside panel bounds without overlap.
        assertContained(panel, layout.closeButton());
        for (SettingsOverlayLayout.TopTabRect tab : layout.topTabs()) {
            assertContained(panel, tab.bounds());
        }
        for (SettingsOverlayLayout.SubTabRect subTab : layout.subTabs()) {
            assertContained(panel, subTab.bounds());
            assertThat(subTab.bounds().intersects(layout.topTabs().getFirst().bounds()))
                    .isFalse();
        }
        List<SettingsOverlayLayout.FilterRowRect> rows = layout.rows();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            assertContained(panel, row.rowBounds());
            assertContained(row.rowBounds(), row.radioBounds());
            assertThat(row.rowBounds().height()).isGreaterThanOrEqualTo(18.0f);
            assertThat(row.rowBounds().intersects(layout.closeButton())).isFalse();
            if (i > 0) {
                assertThat(row.rowBounds().intersects(rows.get(i - 1).rowBounds()))
                        .isFalse();
                assertThat(row.rowBounds().y())
                        .isGreaterThan(rows.get(i - 1).rowBounds().y());
            }
        }
        float lastRowBottom =
                rows.getLast().rowBounds().y() + rows.getLast().rowBounds().height();
        assertThat(layout.footerLineY() - lastRowBottom).isGreaterThanOrEqualTo(8.0f);
    }

    @ParameterizedTest(name = "viewport={0}x{1} rows={2}")
    @CsvSource({"1920,1080,8", "1536,864,6", "1280,800,8", "800,600,8", "640,400,8", "400,240,8", "320,200,8", "1,1,3"})
    @DisplayName("SettingsOverlayLayout clamps cleanly across desktop and minimal viewports without invalid geometry")
    void clampsCleanlyAcrossViewportSizes(int width, int height, int rowCount) {
        var layout = SettingsOverlayLayout.compute(width, height, rowCount);
        OverlayRect panel = layout.panel();
        assertThat(panel.width()).isPositive();
        assertThat(panel.height()).isPositive();
        if (width >= 80 && height >= 80) {
            assertContained(new OverlayRect(0.0f, 0.0f, width, height), panel);
        }
        assertContained(panel, layout.closeButton());
        for (int i = 0; i < layout.topTabs().size(); i++) {
            var tab = layout.topTabs().get(i);
            assertContained(panel, tab.bounds());
            if (i > 0) {
                assertThat(tab.bounds().intersects(layout.topTabs().get(i - 1).bounds()))
                        .isFalse();
            }
        }
        assertThat(layout.rows()).hasSize(rowCount);
        for (var row : layout.rows()) {
            assertContained(panel, row.rowBounds());
            if (width >= 320 && height >= 200) {
                assertThat(row.rowBounds().y() + row.rowBounds().height()).isLessThan(layout.footerLineY());
            }
        }
        if (width >= 320 && height >= 200) {
            assertThat(layout.topTabs().getFirst().bounds().y()).isGreaterThanOrEqualTo(layout.headerY() + 14.0f);
        }
    }

    @Test
    @DisplayName("Language tab layout omits sub-tabs and places language rows below the header divider without overlap")
    void languageTabLayoutOmitsSubTabsAndFitsRowsCleanly() {
        var layout = SettingsOverlayLayout.compute(1000, 700, 2, false);
        assertThat(layout.topTabs()).hasSize(SettingsTab.values().length);
        assertThat(layout.subTabs()).isEmpty();
        assertThat(layout.rows()).hasSize(2);
        assertContained(layout.panel(), layout.closeButton());
        for (var row : layout.rows()) {
            assertContained(layout.panel(), row.rowBounds());
            assertContained(row.rowBounds(), row.radioBounds());
            assertThat(row.rowBounds().y()).isGreaterThan(layout.dividerY());
            assertThat(row.rowBounds().intersects(layout.closeButton())).isFalse();
        }
        assertThat(layout.rows()
                        .get(0)
                        .rowBounds()
                        .intersects(layout.rows().get(1).rowBounds()))
                .isFalse();
    }

    @Test
    @DisplayName(
            "Audio 5-row layout keeps stepper and format pill controls non-overlapping and contained across viewports")
    void audioFiveRowControlsStayContainedAndDisjoint() {
        for (int[] size : new int[][] {{1920, 1080}, {1000, 700}, {640, 400}, {320, 200}, {160, 120}, {1, 1}}) {
            var layout = SettingsOverlayLayout.compute(size[0], size[1], 5, false);
            assertThat(layout.subTabs()).isEmpty();
            assertThat(layout.rows()).hasSize(5);
            for (var tab : layout.topTabs()) {
                assertContained(layout.panel(), tab.bounds());
            }
            for (var row : layout.rows()) {
                OverlayRect bounds = row.rowBounds();
                assertContained(layout.panel(), bounds);

                var stepper = SettingsOverlayLayout.stepperControls(bounds);
                assertContained(bounds, stepper.minusButton());
                assertContained(bounds, stepper.barTrack());
                assertContained(bounds, stepper.plusButton());
                assertThat(stepper.minusButton().intersects(stepper.barTrack())).isFalse();
                assertThat(stepper.barTrack().intersects(stepper.plusButton())).isFalse();
                assertThat(stepper.minusButton().intersects(stepper.plusButton()))
                        .isFalse();
                assertThat(stepper.labelMaxX())
                        .isLessThanOrEqualTo(stepper.minusButton().x());

                var format = SettingsOverlayLayout.formatControls(bounds);
                assertContained(bounds, format.modButton());
                assertContained(bounds, format.fmButton());
                assertThat(format.modButton().intersects(format.fmButton())).isFalse();
                assertThat(format.labelMaxX())
                        .isLessThanOrEqualTo(format.modButton().x());
            }
        }
    }

    @Test
    @DisplayName("Gameplay General sub-tab layout places 2 sub-tabs and 2 rows cleanly below the sub-tab bar")
    void gameplayGeneralSubTabLayoutContainsTwoSubTabsAndTwoRowsCleanly() {
        var layout = SettingsOverlayLayout.compute(1000, 700, 2, GameplaySubTab.values().length);
        assertThat(layout.topTabs()).hasSize(4);
        assertThat(layout.subTabs()).hasSize(2);
        assertThat(layout.subTabs()
                        .get(0)
                        .bounds()
                        .intersects(layout.subTabs().get(1).bounds()))
                .isFalse();
        for (SettingsOverlayLayout.SubTabRect subTab : layout.subTabs()) {
            assertContained(layout.panel(), subTab.bounds());
            assertThat(subTab.bounds().y()).isGreaterThan(layout.dividerY());
        }
        assertThat(layout.rows()).hasSize(2);
        assertContained(layout.panel(), layout.closeButton());
        for (var row : layout.rows()) {
            assertContained(layout.panel(), row.rowBounds());
            assertContained(row.rowBounds(), row.radioBounds());
            assertThat(row.rowBounds().y())
                    .isGreaterThan(layout.subTabs().getFirst().bounds().y()
                            + layout.subTabs().getFirst().bounds().height());
            assertThat(row.rowBounds().intersects(layout.closeButton())).isFalse();
        }
        assertThat(layout.rows()
                        .get(0)
                        .rowBounds()
                        .intersects(layout.rows().get(1).rowBounds()))
                .isFalse();
    }

    @Test
    @DisplayName("Gameplay UI sub-tab layout places 2 sub-tabs and 3 rows cleanly without overlap")
    void gameplayUiSubTabLayoutContainsTwoSubTabsAndThreeRowsCleanly() {
        var layout = SettingsOverlayLayout.compute(1000, 700, 3, GameplaySubTab.values().length);
        assertThat(layout.topTabs()).hasSize(4);
        assertThat(layout.subTabs()).hasSize(2);
        assertThat(layout.subTabs().get(0).index()).isZero();
        assertThat(layout.subTabs().get(1).index()).isEqualTo(1);
        assertThat(layout.subTabs()
                        .get(0)
                        .bounds()
                        .intersects(layout.subTabs().get(1).bounds()))
                .isFalse();
        for (SettingsOverlayLayout.SubTabRect subTab : layout.subTabs()) {
            assertContained(layout.panel(), subTab.bounds());
            assertThat(subTab.bounds().y()).isGreaterThan(layout.dividerY());
        }
        assertThat(layout.rows()).hasSize(3);
        for (int i = 0; i < layout.rows().size(); i++) {
            var row = layout.rows().get(i);
            assertContained(layout.panel(), row.rowBounds());
            assertContained(row.rowBounds(), row.radioBounds());
            assertThat(row.rowBounds().y())
                    .isGreaterThan(layout.subTabs().getFirst().bounds().y()
                            + layout.subTabs().getFirst().bounds().height());
            assertThat(row.rowBounds().intersects(layout.closeButton())).isFalse();
            if (i > 0) {
                assertThat(row.rowBounds().intersects(layout.rows().get(i - 1).rowBounds()))
                        .isFalse();
            }
        }
        assertThatIllegalArgumentException().isThrownBy(() -> SettingsOverlayLayout.compute(1000, 700, 2, -1));
    }

    private static void assertContained(OverlayRect outer, OverlayRect inner) {
        assertThat(inner.x()).isGreaterThanOrEqualTo(outer.x());
        assertThat(inner.y()).isGreaterThanOrEqualTo(outer.y());
        assertThat(inner.x() + inner.width()).isLessThanOrEqualTo(outer.x() + outer.width() + 0.01f);
        assertThat(inner.y() + inner.height()).isLessThanOrEqualTo(outer.y() + outer.height() + 0.01f);
    }
}
