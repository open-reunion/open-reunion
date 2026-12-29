package org.openreunion.ui.screen.colony;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class ColonyUiTest {

    @Test
    @DisplayName("AbsentStaffVisibility hides away builder and fighter across door and window redraws")
    void absentStaffStaysHiddenAcrossDoorAndWindowRedraws() {
        // Absent builder/fighter remain hidden across door/window redraws and are restored on return.
        assertThat(AbsentStaffVisibility.isVisibleInCommandRoom(
                        AbsentStaffVisibility.RedrawKind.DOOR, true, true, false))
                .isFalse();
        assertThat(AbsentStaffVisibility.isVisibleInCommandRoom(
                        AbsentStaffVisibility.RedrawKind.WINDOW, true, true, false))
                .isFalse();
        assertThat(AbsentStaffVisibility.isVisibleInCommandRoom(
                        AbsentStaffVisibility.RedrawKind.CONSOLE, true, false, false))
                .isTrue();
        assertThat(AbsentStaffVisibility.isVisibleInCommandRoom(
                        AbsentStaffVisibility.RedrawKind.DOOR, false, false, false))
                .isFalse();
    }

    @Test
    @DisplayName("ColonyScreenHotspots, Radar geometry, and SurfaceScrollGrid match specs")
    void verifiesColonyHotspotsRadarAndScrollHelpers() {
        TextCatalogue echo = TextCatalogue.keyEcho();
        assertThat(ColonyScreenHotspots.advisorToolbar(true).commandAt(1)).contains(ToolbarCommand.DISK_OPERATIONS);
        assertThat(ColonyScreenHotspots.spaceLocalDialogueToolbar(true).commandAt(0))
                .contains(ToolbarCommand.DISK_OPERATIONS);
        assertThat(ColonyScreenHotspots.diskHotspots(false, echo)).hasSize(8);
        assertThat(ColonyScreenHotspots.diskHotspots(false, echo).get(4).bounds())
                .isEqualTo(PackedHitRect.of(11, 64, 130, 108));
        assertThat(ColonyScreenHotspots.diskHotspots(true, echo).get(4).bounds())
                .isEqualTo(PackedHitRect.of(11, 58, 130, 117));
        assertThat(ColonyScreenHotspots.diskHotspots(false, echo).get(5).bounds())
                .isEqualTo(PackedHitRect.of(217, 183, 23, 13));
        assertThat(ColonyScreenHotspots.diskHotspots(false, echo).get(6).bounds())
                .isEqualTo(PackedHitRect.of(242, 183, 23, 13));
        assertThat(ColonyScreenHotspots.diskHotspots(false, echo).get(7).bounds())
                .isEqualTo(PackedHitRect.of(167, 183, 23, 13));
        assertThat(ColonyScreenHotspots.diskHotspots(false, echo).get(7).caption())
                .isEqualTo(TextKey.HOTSPOT_DSP_TOGGLE.id());

        boolean[] visibleAdvisors = new boolean[] {false, true, false, false};
        var crHotspots = ColonyScreenHotspots.commandRoomHotspots(visibleAdvisors, new String[] {"", "BOB", "", ""});
        assertThat(crHotspots.getFirst().caption()).isEqualTo("BOB");
        assertThat(crHotspots.getFirst().bounds()).isEqualTo(PackedHitRect.of(200, 100, 46, 65));

        SurfaceRadarGeometry scaled2x = SurfaceRadarGeometry.forMapSize(32, 24);
        assertThat(scaled2x.scale()).isEqualTo(2);
        assertThat(scaled2x.radarX()).isEqualTo(14);
        assertThat(scaled2x.radarY()).isEqualTo(145);
        assertThat(scaled2x.viewportBoxZeroBased(1, 2)).isEqualTo(PackedHitRect.of(16, 149, 28, 18));

        SurfaceRadarGeometry scaled1x = SurfaceRadarGeometry.forMapSize(64, 40);
        assertThat(scaled1x.scale()).isEqualTo(1);
        assertThat(SurfaceScrollGrid.deltaForDirection(SurfaceScrollGrid.directionCodeAt(93, 53)))
                .isEqualTo(new SurfaceScrollGrid.ScrollDelta(-1, -1));
        assertThat(SurfaceScrollGrid.deltaForDirection(SurfaceScrollGrid.directionCodeAt(200, 120)))
                .isEqualTo(new SurfaceScrollGrid.ScrollDelta(0, 0));
    }

    @Test
    @DisplayName("ColonyScreenHotspots enforces advisor slot contracts and preserves colony toolbar layouts")
    void enforcesColonyHotspotContractsAndToolbarLayouts() {
        ToolbarSlots suspendedDisk = ColonyScreenHotspots.diskToolbar(true, true);
        assertThat(suspendedDisk)
                .isEqualTo(ToolbarSlots.builder()
                        .add(ToolbarCommand.BACK_TO_MAIN)
                        .add(ToolbarCommand.LOAD)
                        .add(ToolbarCommand.SAVE)
                        .skip()
                        .add(ToolbarCommand.EXIT_TO_DOS)
                        .build());

        assertThat(ColonyScreenHotspots.commandRoomToolbar().hasPageTwo()).isTrue();

        PackedHitRect slotBounds = PackedHitRect.of(245, 103, 50, 97);
        assertThatThrownBy(() ->
                        new ColonyScreenHotspots.CommandRoomAdvisorSlot(1, null, TextKey.HOTSPOT_ROLE_PILOT, 245, 103))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ColonyScreenHotspots.CommandRoomAdvisorSlot(1, slotBounds, null, 245, 103))
                .isInstanceOf(NullPointerException.class);

        assertThat(ColonyScreenHotspots.minerToolbar())
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.PLANET_MAIN, ToolbarCommand.ADD_DROIDS));

        assertThat(ColonyScreenHotspots.colonisationToolbar())
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.OK_BUILD_IT, ToolbarCommand.ABORT));
        assertThat(ColonyScreenHotspots.surfaceToolbar(false, false, true, true))
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BODY_GALACTIC_MAP,
                        ToolbarCommand.PLANET_INFO,
                        ToolbarCommand.SPACEPORT,
                        ToolbarCommand.ADD_MINER_STATION,
                        ToolbarCommand.COLONISATION));
        var colHotspots = ColonyScreenHotspots.colonisationHotspots(
                List.of("Nuclear", "Windtrap", "Builder", "Mine", "Radar", "Housing"));
        assertThat(colHotspots).hasSize(9);
        assertThat(colHotspots.get(5).bounds()).isEqualTo(PackedHitRect.of(110, 130, 64, 64));
    }
}
