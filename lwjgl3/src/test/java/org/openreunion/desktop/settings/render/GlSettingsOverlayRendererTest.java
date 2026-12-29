package org.openreunion.desktop.settings.render;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GlSettingsOverlayRendererTest {
    @ParameterizedTest(name = "footerH={0} lineHeight={1}")
    @CsvSource({"48.0,17.0", "48.0,14.5", "42.46,17.0", "42.0,17.0", "42.0,15.2"})
    @DisplayName(
            "Two-line settings footer centres top-left line-box Y coordinates with balanced clearance and zero overflow")
    void twoLineFooterCentresLineBoxesWithoutOverflow(float footerH, float lineHeight) {
        float footerLineY = 560.0f;
        float footerBottom = footerLineY + footerH;
        GlSettingsOverlayRenderer.FooterTextLayout layout =
                GlSettingsOverlayRenderer.footerTextLayout(footerLineY, footerH, lineHeight);

        assertThat(layout.showSecondary()).isTrue();
        float topGap = layout.primaryY() - footerLineY;
        float bottomGap = footerBottom - (layout.secondaryY() + lineHeight);
        assertThat(topGap).isGreaterThanOrEqualTo(4.0f);
        assertThat(bottomGap).isGreaterThanOrEqualTo(4.0f);
        assertThat(Math.abs(topGap - bottomGap)).isLessThanOrEqualTo(0.01f);
        assertThat(layout.secondaryY() - layout.primaryY()).isGreaterThanOrEqualTo(lineHeight);
    }

    @Test
    @DisplayName("Settings footer drops the secondary hint below the 42px threshold and respects 4px top padding")
    void compactFooterDropsSecondaryHintAndRespectsTopPadding() {
        float footerLineY = 178.0f;
        GlSettingsOverlayRenderer.FooterTextLayout justBelow =
                GlSettingsOverlayRenderer.footerTextLayout(footerLineY, 41.99f, 17.0f);
        assertThat(justBelow.showSecondary()).isFalse();
        assertThat(justBelow.primaryY() - footerLineY).isGreaterThanOrEqualTo(4.0f);

        GlSettingsOverlayRenderer.FooterTextLayout compact =
                GlSettingsOverlayRenderer.footerTextLayout(footerLineY, 22.0f, 17.0f);
        assertThat(compact.showSecondary()).isFalse();
        assertThat(compact.primaryY() - footerLineY).isEqualTo(4.0f);

        GlSettingsOverlayRenderer.FooterTextLayout tinyLine =
                GlSettingsOverlayRenderer.footerTextLayout(footerLineY, 22.0f, 6.0f);
        assertThat(tinyLine.showSecondary()).isFalse();
        assertThat(tinyLine.primaryY() - footerLineY).isEqualTo(6.0f);
    }
}
