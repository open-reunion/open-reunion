package org.openreunion.ui.screen.toolbar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.asset.UiSfxAsset;
import org.openreunion.ui.hit.PackedHitRect;

class ToolbarUiTest {

    @Test
    @DisplayName("ScreenToolbar admits y=32 hit row, splits x=287/288 page arrow, and gates page 2 on slot 7")
    void toolbarEnforcesExactRowBoundsAndPageArrowBoundary() {
        // y=0..32 hits cells 0..5 (48px each -> x=0..287)
        assertThat(ScreenToolbar.hitTest(0, 0, 1, true)).contains(new ScreenToolbar.ToolbarHit.Slot(1));
        assertThat(ScreenToolbar.hitTest(287, 31, 1, true)).contains(new ScreenToolbar.ToolbarHit.Slot(6));
        assertThat(ScreenToolbar.hitTest(287, 32, 1, true)).contains(new ScreenToolbar.ToolbarHit.Slot(6));
        // y=33 is outside toolbar strip
        assertThat(ScreenToolbar.hitTest(24, 33, 1, true)).isEmpty();
        assertThat(ScreenToolbar.hitTest(288, 33, 1, true)).isEmpty();

        // x=288..319 hits page toggle only when slot 7 != 0 (page2Available == true)
        assertThat(ScreenToolbar.hitTest(288, 32, 1, true)).contains(new ScreenToolbar.ToolbarHit.PageToggle());
        assertThat(ScreenToolbar.hitTest(319, 0, 1, true)).contains(new ScreenToolbar.ToolbarHit.PageToggle());
        assertThat(ScreenToolbar.hitTest(288, 16, 1, false)).isEmpty();

        // Page 2 maps cells 0..5 to slots 7..12 only when page 2 is available
        assertThat(ScreenToolbar.hitTest(0, 10, 2, true)).contains(new ScreenToolbar.ToolbarHit.Slot(7));
        assertThat(ScreenToolbar.hitTest(240, 10, 2, true)).contains(new ScreenToolbar.ToolbarHit.Slot(12));
        assertThat(ScreenToolbar.hitTest(0, 10, 2, false)).contains(new ScreenToolbar.ToolbarHit.Slot(1));
    }

    @Test
    @DisplayName("Stacked hotspots award lowest matching index and prioritise toolbar/clock over screen rects")
    void stackedHotspotsPrioritiseToolbarAndLowestIndex() {
        var screenHotspots = List.of(
                PackedHitRect.of(10, 10, 100, 40), PackedHitRect.of(10, 10, 100, 40), PackedHitRect.of(20, 40, 60, 30));

        // Inside both screen[0] and toolbar strip (y=12) -> toolbar wins
        ScreenHotspotTable.HotspotResult toolbarHit =
                ScreenHotspotTable.resolvePriority(40, 12, 1, true, false, screenHotspots);
        assertThat(toolbarHit)
                .isEqualTo(new ScreenHotspotTable.HotspotResult.Toolbar(new ScreenToolbar.ToolbarHit.Slot(1)));

        // Clock boost strip in right of status band ((218, 34)-(319, 45)) takes priority over lower screen rects
        ScreenHotspotTable.HotspotResult clockHit =
                ScreenHotspotTable.resolvePriority(295, 40, 1, true, true, List.of(PackedHitRect.of(0, 0, 320, 200)));
        assertThat(clockHit).isEqualTo(new ScreenHotspotTable.HotspotResult.ClockControl());
        assertThat(ScreenHotspotTable.resolvePriority(218, 34, 1, true, true, List.of()))
                .isEqualTo(new ScreenHotspotTable.HotspotResult.ClockControl());
        assertThat(ScreenHotspotTable.resolvePriority(319, 45, 1, true, true, List.of()))
                .isEqualTo(new ScreenHotspotTable.HotspotResult.ClockControl());
        assertThat(ScreenHotspotTable.resolvePriority(217, 34, 1, true, true, List.of()))
                .isEqualTo(new ScreenHotspotTable.HotspotResult.Miss());
        assertThat(ScreenHotspotTable.resolvePriority(218, 33, 1, true, true, List.of()))
                .isEqualTo(new ScreenHotspotTable.HotspotResult.Miss());
        assertThat(ScreenHotspotTable.resolvePriority(218, 46, 1, true, true, List.of()))
                .isEqualTo(new ScreenHotspotTable.HotspotResult.Miss());

        // Inside screen (y=40 >= 33) -> lowest matching screen index (0) wins over overlapping index 1
        ScreenHotspotTable.HotspotResult screenHit =
                ScreenHotspotTable.resolvePriority(30, 35, 1, true, false, screenHotspots);
        assertThat(screenHit).isEqualTo(new ScreenHotspotTable.HotspotResult.Screen(0));
    }

    @Test
    @DisplayName("ToolbarCommand catalogue preserves icon indices, hover keys, sound effects, and trade-route gating")
    void verifiesToolbarCommandCatalogueContracts() {
        assertThat(ToolbarCommand.values()).hasSize(76);
        long originalCount = 0;
        long extensionCount = 0;
        long synthesisedCount = 0;
        long silentCount = 0;
        Set<TextKey> hoverKeys = EnumSet.noneOf(TextKey.class);
        for (ToolbarCommand command : ToolbarCommand.values()) {
            assertThat(command.hoverKey()).isNotNull();
            assertThat(hoverKeys.add(command.hoverKey()))
                    .as("unique hoverKey for %s", command)
                    .isTrue();
            assertThat(command.hoverKey().id())
                    .as("semantic id for %s", command)
                    .startsWith("cmd.")
                    .doesNotMatch("cmd\\.\\d+");
            if (command.original()) {
                originalCount++;
                assertThat(command.isAvailable(false)).isTrue();
                assertThat(command.iconIndex()).isPresent();
            } else {
                extensionCount++;
                assertThat(command.isAvailable(false)).isFalse();
                assertThat(command.isAvailable(true)).isTrue();
            }
            if (command.iconIndex().isEmpty()) {
                synthesisedCount++;
            } else {
                assertThat(command.iconIndex().getAsInt()).isPositive();
            }
            if (command.soundEffect().isEmpty()) {
                silentCount++;
            }
        }
        assertThat(originalCount).isEqualTo(71);
        assertThat(extensionCount).isEqualTo(5);
        assertThat(synthesisedCount).isEqualTo(3);
        assertThat(silentCount).isEqualTo(13);

        assertThat(ToolbarCommand.ALIEN_PLANETS.iconIndex()).hasValue(67);
        assertThat(ToolbarCommand.ROUTE.iconIndex()).hasValue(7);
        assertThat(ToolbarCommand.ROUTE_OK.iconIndex()).hasValue(53);
        assertThat(ToolbarCommand.ROUTE_ADD.iconIndex()).isEmpty();
        assertThat(ToolbarCommand.ROUTE_DELETE.iconIndex()).isEmpty();
        assertThat(ToolbarCommand.ROUTE_UNDO.iconIndex()).isEmpty();

        TextCatalogue echo = TextCatalogue.keyEcho();
        assertThat(ToolbarCommand.ROUTE.hoverKey(true)).contains(TextKey.CMD_ROUTE);
        assertThat(ToolbarCommand.ROUTE.hoverCaption(true, echo)).isEqualTo(TextKey.CMD_ROUTE.id());
        assertThat(ToolbarCommand.ROUTE.soundEffect()).contains(UiSfxAsset.CONTROLL);
        for (ToolbarCommand cmd : List.of(
                ToolbarCommand.ROUTE,
                ToolbarCommand.ROUTE_ADD,
                ToolbarCommand.ROUTE_DELETE,
                ToolbarCommand.ROUTE_OK,
                ToolbarCommand.ROUTE_UNDO)) {
            assertThat(cmd.hoverKey(false)).isEmpty();
            assertThat(cmd.hoverCaption(false, echo)).isEmpty();
            assertThat(cmd.hoverKey(true)).contains(cmd.hoverKey());
            assertThat(cmd.hoverCaption(true, echo)).isEqualTo(cmd.hoverKey().id());
        }
        assertThat(ToolbarCommand.DISK_OPERATIONS.hoverCaption(false, echo))
                .isEqualTo(TextKey.CMD_DISK_OPERATIONS.id());
        assertThat(ToolbarCommand.ADD_DROIDS.soundEffect()).isEmpty();
        assertThatThrownBy(() -> ToolbarCommand.DISK_OPERATIONS.hoverCaption(false, null))
                .isInstanceOf(NullPointerException.class);
        assertThat(ToolbarCommand.ADD_DROIDS.hoverCaption(false, echo)).isEqualTo(TextKey.CMD_ADD_DROIDS.id());

        // Dormant original command names are absent from ToolbarCommand.
        Set<String> commandNames = new HashSet<>();
        for (ToolbarCommand command : ToolbarCommand.values()) {
            commandNames.add(command.name());
        }
        assertThat(commandNames).doesNotContain("NONE", "TRADE", "RESOURCE_MINE", "TALK_TO_MAN", "DEFEND");
    }

    @Test
    @DisplayName(
            "ToolbarSlots, ScreenHotspot, and body-action tail builder enforce contracts and preserve slot layouts")
    void enforcesToolbarSlotsAndScreenHotspotContracts() {
        assertThat(ToolbarSlots.empty().isEmpty()).isTrue();
        assertThat(ToolbarSlots.empty().hasPageTwo()).isFalse();
        assertThat(ToolbarSlots.empty().presentCommands()).isEmpty();
        assertThat(ToolbarSlots.of()).isSameAs(ToolbarSlots.empty());
        assertThat(ToolbarSlots.of(List.of())).isSameAs(ToolbarSlots.empty());
        assertThat(ToolbarSlots.builder().build()).isSameAs(ToolbarSlots.empty());

        ToolbarSlots sparseDisk = ToolbarSlots.builder()
                .add(ToolbarCommand.BACK_TO_MAIN)
                .add(ToolbarCommand.LOAD)
                .add(ToolbarCommand.SAVE)
                .skip()
                .add(ToolbarCommand.EXIT_TO_DOS)
                .build();
        assertThat(sparseDisk.commandAt(0)).contains(ToolbarCommand.BACK_TO_MAIN);
        assertThat(sparseDisk.commandAt(1)).contains(ToolbarCommand.LOAD);
        assertThat(sparseDisk.commandAt(2)).contains(ToolbarCommand.SAVE);
        assertThat(sparseDisk.commandAt(3)).isEmpty();
        assertThat(sparseDisk.commandAt(4)).contains(ToolbarCommand.EXIT_TO_DOS);
        assertThat(sparseDisk.commandAt(5)).isEmpty();
        assertThat(sparseDisk.hasPageTwo()).isFalse();
        assertThat(sparseDisk.indexOf(ToolbarCommand.EXIT_TO_DOS)).hasValue(4);
        assertThat(sparseDisk.indexOf(ToolbarCommand.GAME_CREDITS)).isEmpty();
        assertThat(sparseDisk.contains(ToolbarCommand.EXIT_TO_DOS)).isTrue();
        assertThat(sparseDisk.contains(ToolbarCommand.GAME_CREDITS)).isFalse();
        assertThat(sparseDisk)
                .hasSameHashCodeAs(ToolbarSlots.builder()
                        .set(0, ToolbarCommand.BACK_TO_MAIN)
                        .set(1, ToolbarCommand.LOAD)
                        .set(2, ToolbarCommand.SAVE)
                        .set(4, ToolbarCommand.EXIT_TO_DOS)
                        .build());

        assertThatThrownBy(() -> ToolbarSlots.of((ToolbarCommand[]) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ToolbarSlots.of((List<ToolbarCommand>) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ToolbarSlots.of(ToolbarCommand.BACK_TO_MAIN, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ToolbarSlots.builder().add(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ToolbarSlots.builder().set(0, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ToolbarSlots.empty().commandAt(12)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> ToolbarSlots.empty().commandAt(-1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> ToolbarSlots.of(
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN,
                        ToolbarCommand.BACK_TO_MAIN))
                .isInstanceOf(IllegalArgumentException.class);

        ToolbarSlots.Builder fullBuilder = ToolbarSlots.builder();
        for (int i = 0; i < ToolbarSlots.SLOT_COUNT; i++) {
            if (i % 2 == 0) {
                fullBuilder.add(ToolbarCommand.BACK_TO_MAIN);
            } else {
                fullBuilder.skip();
            }
        }
        assertThatThrownBy(() -> fullBuilder.add(ToolbarCommand.BACK_TO_MAIN))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(fullBuilder::skip).isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> ToolbarSlots.builder().set(-1, ToolbarCommand.LOAD))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> ToolbarSlots.builder().set(12, ToolbarCommand.LOAD))
                .isInstanceOf(IndexOutOfBoundsException.class);
        ToolbarSlots.Builder cursorBuilder = ToolbarSlots.builder()
                .set(2, ToolbarCommand.LOAD)
                .add(ToolbarCommand.SAVE)
                .set(0, ToolbarCommand.BACK_TO_MAIN)
                .add(ToolbarCommand.EXIT_TO_DOS);
        ToolbarSlots cursorSnapshot = cursorBuilder.build();
        assertThat(cursorSnapshot.commandAt(0)).contains(ToolbarCommand.BACK_TO_MAIN);
        assertThat(cursorSnapshot.commandAt(1)).isEmpty();
        assertThat(cursorSnapshot.commandAt(2)).contains(ToolbarCommand.LOAD);
        assertThat(cursorSnapshot.commandAt(3)).contains(ToolbarCommand.SAVE);
        assertThat(cursorSnapshot.commandAt(4)).contains(ToolbarCommand.EXIT_TO_DOS);

        cursorBuilder.set(0, ToolbarCommand.GAME_CREDITS).add(ToolbarCommand.INFO_BUY);
        assertThat(cursorSnapshot.commandAt(0)).contains(ToolbarCommand.BACK_TO_MAIN);
        assertThat(cursorSnapshot.commandAt(5)).isEmpty();

        ToolbarCommand[] sourceArray = new ToolbarCommand[] {ToolbarCommand.BACK_TO_MAIN, ToolbarCommand.LOAD};
        ToolbarSlots arraySnapshot = ToolbarSlots.of(sourceArray);
        sourceArray[0] = ToolbarCommand.EXIT_TO_DOS;
        assertThat(arraySnapshot.commandAt(0)).contains(ToolbarCommand.BACK_TO_MAIN);

        assertThat(sparseDisk.commandAt(new ScreenToolbar.ToolbarHit.Slot(1))).contains(ToolbarCommand.BACK_TO_MAIN);
        assertThat(sparseDisk.commandAt(new ScreenToolbar.ToolbarHit.Slot(4))).isEmpty();
        assertThatThrownBy(() -> sparseDisk.commandAt((ScreenToolbar.ToolbarHit.Slot) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> sparseDisk.presentCommands().add(ToolbarCommand.LOAD))
                .isInstanceOf(UnsupportedOperationException.class);

        // Slot index 6 empty -> hasPageTwo false even if slot index 7 is occupied.
        ToolbarSlots sparsePageTwo =
                ToolbarSlots.builder().set(7, ToolbarCommand.DISK_OPERATIONS).build();
        assertThat(sparsePageTwo.hasPageTwo()).isFalse();
        ToolbarSlots fullPageTwo = ToolbarSlots.builder()
                .set(ToolbarSlots.SLOTS_PER_PAGE, ToolbarCommand.COMMANDERS)
                .build();
        assertThat(fullPageTwo.hasPageTwo()).isTrue();

        PackedHitRect slotBounds = PackedHitRect.of(245, 103, 50, 97);
        var hotspot = new ScreenHotspot(1, slotBounds, "Pilot", 0, true);
        assertThat(hotspot.toHitRect()).isEqualTo(slotBounds);

        // Stock satellite takes precedence over carried satellite, preserving canonical tail ordering.
        assertThat(ToolbarSlots.builder()
                        .appendBodyActionTail(true, true, true, true, true, true, true)
                        .build())
                .isEqualTo(ToolbarSlots.of(
                        ToolbarCommand.ADD_SATELLITE_STOCK,
                        ToolbarCommand.ADD_SPY_SAT,
                        ToolbarCommand.ADD_SPY_SHIP,
                        ToolbarCommand.ADD_SOLAR_SAT,
                        ToolbarCommand.ADD_MINER_STATION,
                        ToolbarCommand.COLONISATION));
        assertThat(ToolbarSlots.builder()
                        .appendBodyActionTail(false, true, false, false, false, false, false)
                        .build())
                .isEqualTo(ToolbarSlots.of(ToolbarCommand.ADD_SATELLITE));
    }
}
