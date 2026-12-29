package org.openreunion.desktop;

import java.util.List;
import org.openreunion.media.asset.UiScreenPictureAsset;

/** Shared sprite-sheet animation definitions and pacing constants decoupled from UI state and screen renderers. */
final class DesktopSceneAnimations {
    private static final int SCENE_PALETTE_OFFSET = 0x40;

    static final SheetAnimationDef COMMAND_ROOM_RADAR_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA5)
                    .origin(0, 1)
                    .frameSize(19, 21)
                    .gaps(0, 1)
                    .frameCount(38)
                    .framesPerRow(16)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(37, 49, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.loop(5));
    static final SheetAnimationDef COMMAND_ROOM_MONITOR_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA5)
                    .origin(115, 45)
                    .frameSize(12, 14)
                    .gaps(1, 0)
                    .frameCount(10)
                    .framesPerRow(10)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(226, 81, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.loop(6));
    static final SheetAnimationDef COMMAND_ROOM_BUILDER_DOOR_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA4)
                    .origin(0, 0)
                    .frameSize(16, 91)
                    .frameCount(16)
                    .framesPerRow(16)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(205, 70, SCENE_PALETTE_OFFSET).withSkipFrameZero(),
            SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.PING_PONG_HOLD_PEAK, 3)
                    .initialDelayTicks(120)
                    .idlePauseTicks(204)
                    .build());
    static final SheetAnimationDef COMMAND_ROOM_COMMANDERS_DOOR_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA2)
                    .origin(0, 0)
                    .frameSize(18, 89)
                    .frameCount(4)
                    .framesPerRow(4)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(172, 49, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.oneShot(4));
    static final SheetAnimationDef COMMAND_ROOM_INFO_BUY_DOOR_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA1)
                    .origin(0, 0)
                    .frameSize(47, 136)
                    .frameCount(6)
                    .framesPerRow(6)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(273, 57, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.oneShot(4));
    static final SheetAnimationDef COMMAND_ROOM_SHIP_INFO_PHASE1_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA4)
                    .origin(0, 0)
                    .frameSize(16, 91)
                    .frameCount(6)
                    .framesPerRow(6)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(205, 70, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.oneShot(4));
    static final SheetAnimationDef COMMAND_ROOM_SHIP_INFO_PHASE2_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA3)
                    .origin(0, 0)
                    .frameSize(21, 105)
                    .frameCount(4)
                    .framesPerRow(4)
                    .build(),
            SheetAnimationDef.BlitTarget.opaque(202, 56, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.oneShot(5));

    static final int COMMAND_ROOM_LEFT_LIGHT_CYCLE_STEPS = 0xB0;
    static final SheetAnimationDef.TrackPacing COMMAND_ROOM_LEFT_LIGHTS_PACING = SheetAnimationDef.TrackPacing.loop(6);
    static final int COMMAND_ROOM_TOGGLE_LIGHT_CYCLE_STEPS = 2;
    static final SheetAnimationDef.TrackPacing COMMAND_ROOM_TOGGLE_LIGHTS_PACING =
            SheetAnimationDef.TrackPacing.loop(12);

    static final SheetAnimationDef.TrackPacing SURFACE_TERRAIN_PACING = SheetAnimationDef.TrackPacing.loop(6);
    static final int SURFACE_TERRAIN_FRAMES = 3;

    // Open Reunion calibrated 60 Hz presentation pacing for KOCSMAAN.PIC ambient layers A1..A9 (A2 height = 25).
    static final List<SheetAnimationDef> SPACE_LOCAL_BAR_ANIMS = List.of(
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(0, 0)
                            .frameSize(23, 7)
                            .gaps(0, 1)
                            .frameCount(22)
                            .framesPerRow(13)
                            .build(),
                    166,
                    52,
                    SheetAnimationDef.TrackPacing.loop(8)),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(0, 17)
                            .frameSize(24, 25)
                            .gaps(0, 1)
                            .frameCount(14)
                            .framesPerRow(13)
                            .build(),
                    210,
                    79,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 10)
                            .initialDelayTicks(18)
                            .idlePauseTicks(90)
                            .build()),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(24, 44)
                            .frameSize(22, 9)
                            .gaps(0, 1)
                            .frameCount(13)
                            .framesPerRow(13)
                            .build(),
                    210,
                    57,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 9)
                            .initialDelayTicks(5)
                            .idlePauseTicks(30)
                            .build()),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(24, 54)
                            .frameSize(11, 13)
                            .gaps(0, 1)
                            .frameCount(6)
                            .framesPerRow(6)
                            .build(),
                    78,
                    77,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 11)
                            .initialDelayTicks(24)
                            .idlePauseTicks(110)
                            .build()),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(90, 58)
                            .frameSize(16, 9)
                            .gaps(0, 1)
                            .frameCount(14)
                            .framesPerRow(14)
                            .build(),
                    161,
                    78,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 10)
                            .initialDelayTicks(36)
                            .idlePauseTicks(120)
                            .build()),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(0, 68)
                            .frameSize(4, 36)
                            .gaps(0, 1)
                            .frameCount(12)
                            .framesPerRow(12)
                            .build(),
                    233,
                    49,
                    SheetAnimationDef.TrackPacing.loop(7)),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(0, 105)
                            .frameSize(22, 10)
                            .gaps(0, 1)
                            .frameCount(15)
                            .framesPerRow(14)
                            .build(),
                    269,
                    56,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 9)
                            .initialDelayTicks(12)
                            .idlePauseTicks(45)
                            .build()),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(0, 127)
                            .frameSize(16, 17)
                            .gaps(0, 1)
                            .frameCount(32)
                            .framesPerRow(20)
                            .build(),
                    181,
                    82,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 12)
                            .initialDelayTicks(42)
                            .idlePauseTicks(150)
                            .build()),
            barAnim(
                    SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.KOCSMAAN)
                            .origin(0, 163)
                            .frameSize(9, 1)
                            .gaps(0, 1)
                            .frameCount(18)
                            .framesPerRow(18)
                            .build(),
                    267,
                    88,
                    SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 8)
                            .initialDelayTicks(4)
                            .build()));

    static final int DISK_TRAY_STEP_TICKS = 2;
    static final SheetAnimationDef DISK_FLYING_DISC_DEF = new SheetAnimationDef(
            SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.DISKBR)
                    .origin(1, 1)
                    .frameSize(78, 18)
                    .gaps(1, 0)
                    .frameCount(4)
                    .framesPerRow(4)
                    .build(),
            SheetAnimationDef.BlitTarget.keyed(176, 152, SCENE_PALETTE_OFFSET, SCENE_PALETTE_OFFSET),
            SheetAnimationDef.TrackPacing.oneShot(DISK_TRAY_STEP_TICKS));

    private DesktopSceneAnimations() {}

    private static SheetAnimationDef barAnim(
            SheetAnimationDef.SheetGrid grid, int dstX, int dstY, SheetAnimationDef.TrackPacing pacing) {
        return new SheetAnimationDef(
                grid,
                SheetAnimationDef.BlitTarget.keyed(dstX, dstY, SCENE_PALETTE_OFFSET, SCENE_PALETTE_OFFSET),
                pacing);
    }
}
