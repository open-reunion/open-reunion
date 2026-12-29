package org.openreunion.io.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OperatingSystemTest {
    @Test
    @DisplayName("OperatingSystem classifies Windows, macOS, Darwin, Unix, and rejects null os.name")
    void classifiesHostOperatingSystemFamilies() {
        assertThat(OperatingSystem.fromOsName("Windows 11")).isEqualTo(OperatingSystem.WINDOWS);
        assertThat(OperatingSystem.fromOsName("Windows Server 2025")).isEqualTo(OperatingSystem.WINDOWS);
        assertThat(OperatingSystem.fromOsName("Mac OS X")).isEqualTo(OperatingSystem.MACOS);
        assertThat(OperatingSystem.fromOsName("Darwin")).isEqualTo(OperatingSystem.MACOS);
        assertThat(OperatingSystem.fromOsName("Linux")).isEqualTo(OperatingSystem.UNIX);
        assertThat(OperatingSystem.fromOsName("FreeBSD")).isEqualTo(OperatingSystem.UNIX);
        assertThat(OperatingSystem.fromOsName("")).isEqualTo(OperatingSystem.UNIX);
        assertThat(OperatingSystem.current()).isNotNull();

        assertThatThrownBy(() -> OperatingSystem.fromOsName(null)).isInstanceOf(NullPointerException.class);
    }
}
