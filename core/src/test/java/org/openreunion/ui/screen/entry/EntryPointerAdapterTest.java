package org.openreunion.ui.screen.entry;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

class EntryPointerAdapterTest {
    @ParameterizedTest(name = "scene=({0},{1}) -> action={2}")
    @CsvSource({
        "74, 48, NONE",
        "75, 47, NONE",
        "75, 48, OPEN_NEW_GAME_SETUP",
        "250, 75, OPEN_NEW_GAME_SETUP",
        "251, 75, NONE",
        "75, 76, OPEN_ENTRY_DISK",
        "250, 104, OPEN_ENTRY_DISK",
        "75, 105, REQUEST_EXIT",
        "250, 132, REQUEST_EXIT",
        "75, 133, NONE",
        "231, 185, NONE",
        "232, 178, NONE",
        "232, 179, REPLAY_INTRO",
        "315, 196, REPLAY_INTRO",
        "316, 196, NONE",
        "315, 197, NONE",
        "319, 199, NONE"
    })
    @DisplayName(
            "Entry menu hotspot bands match inclusive x=75..250 y bands and bottom-right corner replay band x=232..315, y=179..196")
    void resolvesExactEntryHotspotEdges(int x, int y, String expectedName) {
        var resolved = EntryMenuHotspots.resolve(x, y);
        if ("NONE".equals(expectedName)) {
            assertThat(resolved).isEmpty();
        } else {
            assertThat(resolved).contains(EntryMenuAction.valueOf(expectedName));
        }
    }

    @Test
    @DisplayName("EntryMenuHotspots viewport factory creates a 320x200 SceneViewport with matching transform geometry")
    void createsEntrySceneViewportWithCanonicalDimensions() {
        var entryViewport = EntryMenuHotspots.viewport(1250.0, 875.0);
        var directViewport = new SceneViewport(320, 200, 1250.0, 875.0);

        assertThat(entryViewport.sceneWidth()).isEqualTo(320);
        assertThat(entryViewport.sceneHeight()).isEqualTo(200);
        assertThat(entryViewport.scale()).isEqualTo(directViewport.scale());
        assertThat(entryViewport.offsetX()).isEqualTo(directViewport.offsetX());
        assertThat(entryViewport.offsetY()).isEqualTo(directViewport.offsetY());
    }

    @Test
    @DisplayName(
            "Pointer adapter starts disarmed, consumes misses, blocks button-switch retrigger, and accepts both buttons")
    void enforcesReleaseBeforePressAndMissConsumption() {
        var viewport = EntryMenuHotspots.viewport(1000.0, 700.0);
        var adapter = new EntryPointerAdapter();
        var setupPoint = viewport.sceneToViewport(120.5, 60.5);
        var diskPoint = viewport.sceneToViewport(120.5, 90.5);
        var missPoint = viewport.sceneToViewport(10.5, 10.5);

        assertThat(adapter.isArmed()).isFalse();
        // Press while initially disarmed does not trigger.
        assertThat(adapter.observe(PointerButtons.LEFT_BUTTON_BIT, setupPoint.x(), setupPoint.y(), viewport))
                .isEmpty();

        // Both buttons must be released to arm.
        assertThat(adapter.observe(0, setupPoint.x(), setupPoint.y(), viewport)).isEmpty();
        assertThat(adapter.isArmed()).isTrue();

        // Miss in letterbox consumes the release without triggering.
        assertThat(adapter.observe(PointerButtons.LEFT_BUTTON_BIT, 50.0, 10.0, viewport))
                .isEmpty();
        assertThat(adapter.isArmed()).isFalse();
        // Holding button into hotspot still cannot trigger until released.
        assertThat(adapter.observe(PointerButtons.LEFT_BUTTON_BIT, setupPoint.x(), setupPoint.y(), viewport))
                .isEmpty();

        // Miss inside scene consumes the release as well.
        adapter.observe(0, 0.0, 0.0, viewport);
        assertThat(adapter.observe(PointerButtons.RIGHT_BUTTON_BIT, missPoint.x(), missPoint.y(), viewport))
                .isEmpty();
        assertThat(adapter.isArmed()).isFalse();

        // Release, then trigger with right button.
        adapter.observe(0, 0.0, 0.0, viewport);
        assertThat(adapter.observe(PointerButtons.RIGHT_BUTTON_BIT, diskPoint.x(), diskPoint.y(), viewport))
                .contains(EntryMenuAction.OPEN_ENTRY_DISK);

        // Switching from right to left without releasing both buttons cannot retrigger.
        assertThat(adapter.observe(
                        PointerButtons.LEFT_BUTTON_BIT | PointerButtons.RIGHT_BUTTON_BIT,
                        setupPoint.x(),
                        setupPoint.y(),
                        viewport))
                .isEmpty();
        assertThat(adapter.observe(PointerButtons.LEFT_BUTTON_BIT, setupPoint.x(), setupPoint.y(), viewport))
                .isEmpty();

        // Releasing both re-arms; left click triggers setup.
        adapter.observe(0, 0.0, 0.0, viewport);
        assertThat(adapter.observe(PointerButtons.LEFT_BUTTON_BIT, setupPoint.x(), setupPoint.y(), viewport))
                .contains(EntryMenuAction.OPEN_NEW_GAME_SETUP);

        // Releasing both re-arms; left click on bottom-right replay corner triggers REPLAY_INTRO.
        var replayPoint = viewport.sceneToViewport(274.5, 187.5);
        adapter.observe(0, 0.0, 0.0, viewport);
        assertThat(adapter.observe(PointerButtons.LEFT_BUTTON_BIT, replayPoint.x(), replayPoint.y(), viewport))
                .contains(EntryMenuAction.REPLAY_INTRO);
    }
}
