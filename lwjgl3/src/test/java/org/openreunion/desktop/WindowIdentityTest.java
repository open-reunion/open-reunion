package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.InvokeInstruction;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WindowIdentityTest {
    @Test
    @DisplayName("The runtime backend applies desktop identity after resetting hints and before creating a window")
    void creationOrder() throws IOException {
        try (var stream = Lwjgl3Application.class.getResourceAsStream("Lwjgl3Application.class")) {
            var method = ClassFile.of().parse(stream.readAllBytes()).methods().stream()
                    .filter(m -> m.methodName().equalsString("createGlfwWindow"))
                    .findFirst()
                    .orElseThrow();
            var calls = method.code()
                    .orElseThrow()
                    .elementStream()
                    .filter(InvokeInstruction.class::isInstance)
                    .map(InvokeInstruction.class::cast)
                    .map(i -> i.name().stringValue())
                    .toList();
            assertThat(calls).containsSubsequence("glfwDefaultWindowHints", "applyDesktopIdentity", "glfwCreateWindow");
        }
    }

    @Test
    @DisplayName("The transformed libGDX backend JAR carries an Apache-2.0 Section 4(b) modification marker")
    void modificationMarkerInBackendJar() throws IOException, URISyntaxException {
        var codeSource = Lwjgl3Application.class.getProtectionDomain().getCodeSource();
        assertThat(codeSource).isNotNull();
        assertThat(codeSource.getLocation()).isNotNull();
        Path archivePath = Path.of(codeSource.getLocation().toURI());
        assertThat(archivePath).isRegularFile();

        try (var zip = new ZipFile(archivePath.toFile(), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getEntry("META-INF/OPEN-REUNION-MODIFICATIONS.txt");
            assertThat(entry)
                    .as("Expected META-INF/OPEN-REUNION-MODIFICATIONS.txt inside %s", archivePath)
                    .isNotNull();
            try (var stream = zip.getInputStream(entry)) {
                String notice = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                assertThat(notice)
                        .contains(
                                "Apache License, Version 2.0",
                                "Section 4(b)",
                                "Lwjgl3Application.class",
                                "createGlfwWindow",
                                "applyDesktopIdentity",
                                "2026-12-17");
            }
        }
    }
}
