package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bytecode architecture guardrails for {@code org.openreunion.desktop} enforcing an acyclic class graph, narrow
 * {@link DesktopApplication} exposure, renderer isolation for {@link DesktopUiState}, and toolkit quarantine for
 * {@link DesktopBootstrapCoordinator}.
 */
class DesktopArchitectureGuardrailTest {
    private static final String DESKTOP_PKG = "org/openreunion/desktop/";
    private static final String DESKTOP_LAUNCHER = "DesktopLauncher";
    private static final String DESKTOP_APPLICATION = "DesktopApplication";
    private static final String DESKTOP_UI_STATE = "DesktopUiState";
    private static final String DESKTOP_BOOTSTRAP = "DesktopBootstrapCoordinator";

    private static final List<String> BANNED_TOOLKIT_PREFIXES =
            List.of("com/badlogic/gdx/", "org/lwjgl/", "java/awt/", "javax/swing/");

    @Test
    @DisplayName("Desktop top-level class graph excluding DesktopLauncher contains zero dependency cycles")
    void desktopClassGraphIsAcyclic() throws IOException, URISyntaxException {
        Map<String, Set<String>> edges = scanDesktopTopLevelEdges();
        assertThat(edges.size()).isGreaterThan(30);

        List<List<String>> cycles = findNonTrivialSccs(edges, Set.of(DESKTOP_LAUNCHER));
        assertThat(cycles)
                .as("Strongly connected components inside org.openreunion.desktop (excluding DesktopLauncher)")
                .isEmpty();
    }

    @Test
    @DisplayName("DesktopApplication is referenced only by DesktopLauncher and itself")
    void desktopApplicationReferencedOnlyByLauncher() throws IOException, URISyntaxException {
        Map<String, Set<String>> edges = scanDesktopTopLevelEdges();
        List<String> unexpectedCallers = new ArrayList<>();
        for (var entry : edges.entrySet()) {
            if (entry.getKey().equals(DESKTOP_APPLICATION) || entry.getKey().equals(DESKTOP_LAUNCHER)) {
                continue;
            }
            if (entry.getValue().contains(DESKTOP_APPLICATION)) {
                unexpectedCallers.add(entry.getKey());
            }
        }
        assertThat(unexpectedCallers).isEmpty();
    }

    @Test
    @DisplayName("DesktopUiState holds zero bytecode references to renderers or DesktopScreenCompositor")
    void desktopUiStateHasNoRendererReferences() throws IOException, URISyntaxException {
        Map<String, Set<String>> edges = scanDesktopTopLevelEdges();
        Set<String> uiDeps = edges.getOrDefault(DESKTOP_UI_STATE, Set.of());
        List<String> forbidden = uiDeps.stream()
                .filter(name -> name.endsWith("Renderer") || name.equals("DesktopScreenCompositor"))
                .toList();
        assertThat(forbidden).isEmpty();
    }

    @Test
    @DisplayName("DesktopBootstrapCoordinator holds zero references to libGDX, LWJGL, AWT, or Swing toolkits")
    void bootstrapCoordinatorQuarantinesToolkits() throws IOException, URISyntaxException {
        List<String> violations = new ArrayList<>();
        Path root = desktopClassesDirectory();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> matches = walk.filter(p -> p.getFileName().toString().startsWith(DESKTOP_BOOTSTRAP)
                            && p.toString().endsWith(".class"))
                    .toList();
            assertThat(matches).isNotEmpty();
            for (Path classFile : matches) {
                ClassModel model = ClassFile.of().parse(Files.readAllBytes(classFile));
                String owner = model.thisClass().asInternalName();
                for (PoolEntry entry : model.constantPool()) {
                    String ref = switch (entry) {
                        case ClassEntry ce -> ce.asInternalName();
                        case Utf8Entry ue -> ue.stringValue();
                        default -> null;
                    };
                    if (ref == null) {
                        continue;
                    }
                    for (String banned : BANNED_TOOLKIT_PREFIXES) {
                        if (ref.contains(banned)) {
                            violations.add(owner + " -> " + ref);
                        }
                    }
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    private static Path desktopClassesDirectory() throws URISyntaxException {
        Path location = Path.of(DesktopApplication.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        return location.resolve("org/openreunion/desktop");
    }

    private static Map<String, Set<String>> scanDesktopTopLevelEdges() throws IOException, URISyntaxException {
        Path dir = desktopClassesDirectory();
        Map<String, Set<String>> edges = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> classFiles = files.filter(
                            p -> Files.isRegularFile(p) && p.toString().endsWith(".class"))
                    .toList();
            for (Path classFile : classFiles) {
                ClassModel model = ClassFile.of().parse(Files.readAllBytes(classFile));
                String src = topLevelName(model.thisClass().asInternalName());
                if (src == null) {
                    continue;
                }
                Set<String> targets = edges.computeIfAbsent(src, _ -> new TreeSet<>());
                for (PoolEntry entry : model.constantPool()) {
                    if (entry instanceof ClassEntry ce) {
                        addEdge(src, ce.asInternalName(), targets);
                    }
                }
                for (var field : model.fields()) {
                    addDescriptorEdges(src, field.fieldType().stringValue(), targets);
                }
                for (var method : model.methods()) {
                    addDescriptorEdges(src, method.methodType().stringValue(), targets);
                }
            }
        }
        return edges;
    }

    private static void addEdge(String src, String internalName, Set<String> targets) {
        String dst = topLevelName(internalName);
        if (dst != null && !dst.equals(src)) {
            targets.add(dst);
        }
    }

    private static void addDescriptorEdges(String src, String descriptor, Set<String> targets) {
        int pos = 0;
        while (pos < descriptor.length()) {
            int start = descriptor.indexOf('L', pos);
            if (start < 0) {
                break;
            }
            int end = descriptor.indexOf(';', start + 1);
            if (end < 0) {
                break;
            }
            addEdge(src, descriptor.substring(start + 1, end), targets);
            pos = end + 1;
        }
    }

    private static String topLevelName(String internalName) {
        if (!internalName.startsWith(DESKTOP_PKG)) {
            return null;
        }
        String rest = internalName.substring(DESKTOP_PKG.length());
        if (rest.contains("/")) {
            return null;
        }
        int dollar = rest.indexOf('$');
        return dollar >= 0 ? rest.substring(0, dollar) : rest;
    }

    private static List<List<String>> findNonTrivialSccs(Map<String, Set<String>> edges, Set<String> excluded) {
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> low = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> onStack = new HashSet<>();
        List<List<String>> cycles = new ArrayList<>();
        int[] nextIdx = {0};

        for (String node : edges.keySet()) {
            if (!excluded.contains(node) && !index.containsKey(node)) {
                tarjan(node, edges, excluded, index, low, stack, onStack, cycles, nextIdx);
            }
        }
        return cycles;
    }

    private static void tarjan(
            String v,
            Map<String, Set<String>> edges,
            Set<String> excluded,
            Map<String, Integer> index,
            Map<String, Integer> low,
            Deque<String> stack,
            Set<String> onStack,
            List<List<String>> cycles,
            int[] nextIdx) {
        index.put(v, nextIdx[0]);
        low.put(v, nextIdx[0]);
        nextIdx[0]++;
        stack.push(v);
        onStack.add(v);

        for (String w : edges.getOrDefault(v, Set.of())) {
            if (excluded.contains(w)) {
                continue;
            }
            if (!index.containsKey(w)) {
                tarjan(w, edges, excluded, index, low, stack, onStack, cycles, nextIdx);
                low.put(v, Math.min(low.get(v), low.get(w)));
            } else if (onStack.contains(w)) {
                low.put(v, Math.min(low.get(v), index.get(w)));
            }
        }

        if (low.get(v).equals(index.get(v))) {
            List<String> comp = new ArrayList<>();
            while (true) {
                String w = stack.pop();
                onStack.remove(w);
                comp.add(w);
                if (w.equals(v)) {
                    break;
                }
            }
            if (comp.size() > 1) {
                cycles.add(comp.stream().sorted().toList());
            }
        }
    }
}
