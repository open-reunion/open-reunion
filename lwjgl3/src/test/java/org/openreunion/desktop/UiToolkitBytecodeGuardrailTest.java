package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.session.PlaySession;

class UiToolkitBytecodeGuardrailTest {
    private static final List<String> BANNED_TOOLKIT_PREFIXES = List.of(
            "com/badlogic/gdx/scenes/scene2d/",
            "com/badlogic/gdx/graphics/g2d/BitmapFont",
            "com/badlogic/gdx/graphics/g2d/SpriteBatch",
            "com/badlogic/gdx/graphics/g2d/freetype/FreeTypeFontGenerator",
            "com/badlogic/gdx/graphics/glutils/ShapeRenderer",
            "java/awt/",
            "javax/swing/");

    private static final Set<String> QUARANTINED_RENDERER_PREFIXES = Set.of(
            "org/openreunion/desktop/MediaBootstrapRenderer",
            "org/openreunion/desktop/NewGameSetupRenderer",
            "org/openreunion/desktop/DesktopUiFont",
            "org/openreunion/desktop/settings/render/GlSettingsOverlayRenderer");

    @Test
    @DisplayName(
            "Core and desktop bytecode quarantine SpriteBatch, ShapeRenderer, BitmapFont, FreeType, Scene2D, AWT, and Swing")
    void coreAndDesktopBytecodeQuarantineSyntheticToolkits() throws IOException, URISyntaxException {
        List<String> violations = new ArrayList<>();
        int scannedDesktopClasses = scanLocation(DesktopApplication.class, violations);
        int scannedCoreClasses = scanLocation(PlaySession.class, violations);

        assertThat(scannedDesktopClasses).isGreaterThan(10);
        assertThat(scannedCoreClasses).isGreaterThan(30);
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Original canvas presenter emits zero SpriteBatch draws after single quad presentation")
    void originalCanvasPresenterEmitsZeroPostBlitBatchCalls() {
        var presenter = new OriginalCanvasPresenter();
        try {
            assertThat(presenter.postBlitBatchCalls()).isZero();
        } finally {
            presenter.dispose();
        }
    }

    private static int scanLocation(Class<?> anchor, List<String> violations) throws IOException, URISyntaxException {
        Path location = Path.of(
                anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (Files.isDirectory(location)) {
            int count = 0;
            try (Stream<Path> walk = Files.walk(location)) {
                List<Path> classFiles =
                        walk.filter(p -> p.toString().endsWith(".class")).toList();
                for (Path classFile : classFiles) {
                    inspectClassBytes(Files.readAllBytes(classFile), violations);
                    count++;
                }
            }
            return count;
        }
        int count = 0;
        try (JarFile jar = new JarFile(location.toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                    try (InputStream in = jar.getInputStream(entry)) {
                        inspectClassBytes(in.readAllBytes(), violations);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private static void inspectClassBytes(byte[] bytes, List<String> violations) {
        ClassModel model = ClassFile.of().parse(bytes);
        String internalName = model.thisClass().asInternalName();
        boolean quarantinedAllowed = isQuarantinedPreCampaignClass(internalName);

        for (PoolEntry entry : model.constantPool()) {
            String ref = switch (entry) {
                case ClassEntry classEntry -> classEntry.asInternalName();
                case Utf8Entry utf8Entry -> utf8Entry.stringValue();
                default -> null;
            };
            if (ref == null) {
                continue;
            }
            if (!quarantinedAllowed) {
                for (String banned : BANNED_TOOLKIT_PREFIXES) {
                    if (ref.contains(banned)) {
                        violations.add(internalName + " -> banned reference [" + ref + "]");
                    }
                }
            }
        }
    }

    private static boolean isQuarantinedPreCampaignClass(String internalName) {
        for (String prefix : QUARANTINED_RENDERER_PREFIXES) {
            if (internalName.equals(prefix) || internalName.startsWith(prefix + "$")) {
                return true;
            }
        }
        return false;
    }
}
