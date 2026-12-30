package org.openreunion.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BuildVersionTest {

    @Test
    @DisplayName("BuildVersion loads a non-blank version from the generated build-info classpath resource")
    void loadsVersionFromGeneratedResource() {
        String current = BuildVersion.current();
        assertThat(current).isNotBlank().doesNotContain("\n", "\r");
        assertThat(BuildVersion.displayLabel()).isNotBlank().doesNotContain("\n", "\r");
    }

    @Test
    @DisplayName("BuildVersion.resolve prefers build-info resource over manifest and falls back to dev cleanly")
    void resolveAppliesPrecedenceAndSanitisesInvalidValues() {
        var releaseStream = new ByteArrayInputStream("version=1.0.0-rc5\n".getBytes(StandardCharsets.UTF_8));
        assertThat(BuildVersion.resolve(releaseStream, "9.9.9")).isEqualTo("1.0.0-rc5");

        var devStream = new ByteArrayInputStream("version= 1.0.0-rc4-dev+ba0fcc3 \n".getBytes(StandardCharsets.UTF_8));
        assertThat(BuildVersion.resolve(devStream, "9.9.9")).isEqualTo("1.0.0-rc4-dev+ba0fcc3");

        assertThat(BuildVersion.resolve(null, "1.0.0-rc5")).isEqualTo("1.0.0-rc5");
        assertThat(BuildVersion.resolve(null, null)).isEqualTo(BuildVersion.FALLBACK);
        assertThat(BuildVersion.resolve(null, "   ")).isEqualTo(BuildVersion.FALLBACK);

        var blankStream = new ByteArrayInputStream("version=   \n".getBytes(StandardCharsets.UTF_8));
        assertThat(BuildVersion.resolve(blankStream, "1.2.3")).isEqualTo("1.2.3");

        var controlCharStream = new ByteArrayInputStream("version=1.0.0\\u0007\n".getBytes(StandardCharsets.UTF_8));
        assertThat(BuildVersion.resolve(controlCharStream, "1.2.3")).isEqualTo("1.2.3");

        var malformedUnicode = new ByteArrayInputStream("version=\\uZZZZ\n".getBytes(StandardCharsets.UTF_8));
        assertThat(BuildVersion.resolve(malformedUnicode, "1.2.3")).isEqualTo("1.2.3");
    }

    @Test
    @DisplayName(
            "BuildVersion.normaliseDisplayLabel shortens bare 0.0.0-dev to dev while preserving release and SHA labels")
    void normaliseDisplayLabelFormatsFallbacksAndReleases() {
        assertThat(BuildVersion.normaliseDisplayLabel("0.0.0-dev")).isEqualTo("dev");
        assertThat(BuildVersion.normaliseDisplayLabel("")).isEqualTo("dev");
        assertThat(BuildVersion.normaliseDisplayLabel(null)).isEqualTo("dev");
        assertThat(BuildVersion.normaliseDisplayLabel("1.0.0-rc5")).isEqualTo("1.0.0-rc5");
        assertThat(BuildVersion.normaliseDisplayLabel("1.0.0-rc4-dev+ba0fcc3")).isEqualTo("1.0.0-rc4-dev+ba0fcc3");
        assertThat(BuildVersion.normaliseDisplayLabel("0.0.0-dev+1234567")).isEqualTo("0.0.0-dev+1234567");
    }
}
