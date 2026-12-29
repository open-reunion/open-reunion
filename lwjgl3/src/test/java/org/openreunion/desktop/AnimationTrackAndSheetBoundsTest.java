package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PreparedSurfaceMap;
import org.openreunion.testing.OriginalMediaAssumptions;

class AnimationTrackAndSheetBoundsTest {

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs();
    }

    @Test
    @DisplayName(
            "AnimationTrack evaluates LOOP, PING_PONG, PING_PONG_HOLD_PEAK, ONE_SHOT, initial delays, idle pauses, and reset cleanly")
    void animationTrackEvaluatesAllCycleModesDelaysPausesAndReset() {
        // LOOP with initialDelay=4 and idlePause=6 over 3 frames at 2 ticks/frame
        var loopTrack = new AnimationTrack(
                3,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 2)
                        .initialDelayTicks(4)
                        .idlePauseTicks(6)
                        .build());
        var observedLoop = new ArrayList<Integer>();
        for (int t = 0; t < 20; t++) {
            observedLoop.add(loopTrack.frameIndex());
            if (t < 4 || (t >= 10 && t < 16)) {
                assertThat(loopTrack.isActive()).isFalse();
            } else {
                assertThat(loopTrack.isActive()).isTrue();
            }
            loopTrack.advanceOneTick();
        }
        assertThat(observedLoop).containsExactly(0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1);

        // PING_PONG over 4 frames at 1 tick/frame: 0,1,2,3,2,1, 0,1,...
        var pingPong = new AnimationTrack(
                4,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.PING_PONG, 1)
                        .build());
        var observedPingPong = new ArrayList<Integer>();
        for (int t = 0; t < 8; t++) {
            observedPingPong.add(pingPong.frameIndex());
            pingPong.advanceOneTick();
        }
        assertThat(observedPingPong).containsExactly(0, 1, 2, 3, 2, 1, 0, 1);

        // PING_PONG_HOLD_PEAK over 3 frames: 0,1,2,2,1,0
        var holdPeak = new AnimationTrack(
                3,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.PING_PONG_HOLD_PEAK, 1)
                        .build());
        var observedHoldPeak = new ArrayList<Integer>();
        for (int t = 0; t < 7; t++) {
            observedHoldPeak.add(holdPeak.frameIndex());
            holdPeak.advanceOneTick();
        }
        assertThat(observedHoldPeak).containsExactly(0, 1, 2, 2, 1, 0, 0);

        // Command Room Builder door exact parity: 120 delay + 96 active (0..15, 15..0 at 3 tpf) + 204 idle pause
        var builderDoor = AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_BUILDER_DOOR_DEF);
        for (int t = 0; t < 120; t++) {
            assertThat(builderDoor.frameIndex()).isZero();
            assertThat(builderDoor.isActive()).isFalse();
            builderDoor.advanceOneTick();
        }
        assertThat(builderDoor.frameIndex()).isZero();
        assertThat(builderDoor.isActive()).isTrue();
        for (int t = 120; t < 168; t++) {
            assertThat(builderDoor.frameIndex()).isEqualTo((t - 120) / 3);
            builderDoor.advanceOneTick();
        }
        for (int t = 168; t < 216; t++) {
            assertThat(builderDoor.frameIndex()).isEqualTo(15 - ((t - 168) / 3));
            builderDoor.advanceOneTick();
        }
        for (int t = 216; t < 420; t++) {
            assertThat(builderDoor.frameIndex()).isZero();
            assertThat(builderDoor.isActive()).isFalse();
            builderDoor.advanceOneTick();
        }
        assertThat(builderDoor.isActive()).isTrue();

        // ONE_SHOT Command Room Commanders door (4 frames at 4 tpf -> completes at tick 16)
        var cmdDoor = AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF);
        for (int t = 0; t < 16; t++) {
            assertThat(cmdDoor.frameIndex()).isEqualTo(t / 4);
            assertThat(cmdDoor.isCompleted()).isFalse();
            assertThat(cmdDoor.isActive()).isTrue();
            cmdDoor.advanceOneTick();
        }
        assertThat(cmdDoor.frameIndex()).isEqualTo(3);
        assertThat(cmdDoor.isCompleted()).isTrue();
        assertThat(cmdDoor.isActive()).isFalse();
        cmdDoor.reset();
        assertThat(cmdDoor.elapsedTicks()).isZero();
        assertThat(cmdDoor.frameIndex()).isZero();
        assertThat(cmdDoor.isCompleted()).isFalse();

        // ONE_SHOT Command Room Info-Buy door (6 frames at 4 tpf -> completes at tick 24)
        var infoBuyDoor = AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_INFO_BUY_DOOR_DEF);
        for (int t = 0; t < 24; t++) {
            assertThat(infoBuyDoor.frameIndex()).isEqualTo(t / 4);
            assertThat(infoBuyDoor.isCompleted()).isFalse();
            assertThat(infoBuyDoor.isActive()).isTrue();
            infoBuyDoor.advanceOneTick();
        }
        assertThat(infoBuyDoor.frameIndex()).isEqualTo(5);
        assertThat(infoBuyDoor.isCompleted()).isTrue();
        assertThat(infoBuyDoor.isActive()).isFalse();

        // ONE_SHOT Command Room Ship Info Phase 1 (6 frames at 4 tpf -> 24 ticks) + Phase 2 (4 frames at 5 tpf -> 20
        // ticks)
        var shipInfoPhase1 = AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE1_DEF);
        for (int t = 0; t < 24; t++) {
            assertThat(shipInfoPhase1.frameIndex()).isEqualTo(t / 4);
            assertThat(shipInfoPhase1.isCompleted()).isFalse();
            shipInfoPhase1.advanceOneTick();
        }
        assertThat(shipInfoPhase1.isCompleted()).isTrue();
        var shipInfoPhase2 = AnimationTrack.of(DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE2_DEF);
        for (int t = 0; t < 20; t++) {
            assertThat(shipInfoPhase2.frameIndex()).isEqualTo(t / 5);
            assertThat(shipInfoPhase2.isCompleted()).isFalse();
            shipInfoPhase2.advanceOneTick();
        }
        assertThat(shipInfoPhase2.isCompleted()).isTrue();

        assertThatThrownBy(() -> SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.ONE_SHOT, 2)
                        .idlePauseTicks(1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.TrackPacing.loop(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 1)
                        .initialDelayTicks(-1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.LOOP, 1)
                        .idlePauseTicks(-1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AnimationTrack(0, SheetAnimationDef.TrackPacing.loop(1)))
                .isInstanceOf(IllegalArgumentException.class);

        // Single-frame edge cases across all 4 cycle modes
        for (SheetAnimationDef.CycleMode mode : SheetAnimationDef.CycleMode.values()) {
            var singlePacing = SheetAnimationDef.TrackPacing.builder(mode, 2)
                    .initialDelayTicks(1)
                    .idlePauseTicks(mode == SheetAnimationDef.CycleMode.ONE_SHOT ? 0 : 1)
                    .build();
            var singleTrack = new AnimationTrack(1, singlePacing);
            assertThat(singleTrack.frameIndex()).isZero();
            assertThat(singleTrack.isActive()).isFalse();
            singleTrack.advanceOneTick();
            assertThat(singleTrack.frameIndex()).isZero();
            assertThat(singleTrack.isActive()).isTrue();
            singleTrack.advanceOneTick();
            singleTrack.advanceOneTick();
            assertThat(singleTrack.frameIndex()).isZero();
            assertThat(singleTrack.isCompleted()).isEqualTo(mode == SheetAnimationDef.CycleMode.ONE_SHOT);
        }

        // 2-frame PING_PONG & PING_PONG_HOLD_PEAK plus PING_PONG idlePause and ONE_SHOT initialDelay
        var twoFramePingPong = new AnimationTrack(
                2,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.PING_PONG, 1)
                        .build());
        var twoFrameObserved = new ArrayList<Integer>();
        for (int t = 0; t < 4; t++) {
            twoFrameObserved.add(twoFramePingPong.frameIndex());
            twoFramePingPong.advanceOneTick();
        }
        assertThat(twoFrameObserved).containsExactly(0, 1, 0, 1);

        var twoFrameHold = new AnimationTrack(
                2,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.PING_PONG_HOLD_PEAK, 1)
                        .build());
        var twoHoldObserved = new ArrayList<Integer>();
        for (int t = 0; t < 6; t++) {
            twoHoldObserved.add(twoFrameHold.frameIndex());
            twoFrameHold.advanceOneTick();
        }
        assertThat(twoHoldObserved).containsExactly(0, 1, 1, 0, 0, 1);

        var pausedPingPong = new AnimationTrack(
                3,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.PING_PONG, 1)
                        .idlePauseTicks(3)
                        .build());
        var pausedPingObserved = new ArrayList<Integer>();
        for (int t = 0; t < 9; t++) {
            pausedPingObserved.add(pausedPingPong.frameIndex());
            pausedPingPong.advanceOneTick();
        }
        assertThat(pausedPingObserved).containsExactly(0, 1, 2, 1, 0, 0, 0, 0, 1);

        var delayedOneShot = new AnimationTrack(
                4,
                SheetAnimationDef.TrackPacing.builder(SheetAnimationDef.CycleMode.ONE_SHOT, 2)
                        .initialDelayTicks(3)
                        .build());
        for (int t = 0; t < 3; t++) {
            assertThat(delayedOneShot.isActive()).isFalse();
            assertThat(delayedOneShot.frameIndex()).isZero();
            assertThat(delayedOneShot.isCompleted()).isFalse();
            delayedOneShot.advanceOneTick();
        }
        for (int t = 0; t < 8; t++) {
            assertThat(delayedOneShot.isActive()).isTrue();
            assertThat(delayedOneShot.frameIndex()).isEqualTo(t / 2);
            assertThat(delayedOneShot.isCompleted()).isFalse();
            delayedOneShot.advanceOneTick();
        }
        assertThat(delayedOneShot.isCompleted()).isTrue();
        assertThat(delayedOneShot.isActive()).isFalse();

        // SheetGrid / BlitTarget validation plus skipFrameZero and OOB blit safety
        assertThatThrownBy(() -> SheetAnimationDef.SheetGrid.builder(null)
                        .frameSize(1, 1)
                        .frameCount(1)
                        .framesPerRow(1)
                        .build())
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA1)
                        .origin(-1, 0)
                        .frameSize(1, 1)
                        .frameCount(1)
                        .framesPerRow(1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA1)
                        .frameSize(0, 1)
                        .frameCount(1)
                        .framesPerRow(1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA1)
                        .frameSize(1, 1)
                        .gaps(-1, 0)
                        .frameCount(1)
                        .framesPerRow(1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA1)
                        .frameSize(1, 1)
                        .frameCount(0)
                        .framesPerRow(1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.BlitTarget.keyed(0, 0, 0, -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SheetAnimationDef.BlitTarget.keyed(0, 0, 0, 256))
                .isInstanceOf(IllegalArgumentException.class);

        var skipZeroDef = new SheetAnimationDef(
                SheetAnimationDef.SheetGrid.builder(UiScreenPictureAsset.MAINA1)
                        .frameSize(2, 2)
                        .frameCount(2)
                        .framesPerRow(2)
                        .build(),
                SheetAnimationDef.BlitTarget.opaque(10, 10, 0x40).withSkipFrameZero(),
                SheetAnimationDef.TrackPacing.loop(1));
        var tinySheet = new IndexedPicture(
                4, 2, new byte[] {1, 1, 2, 2, 1, 1, 2, 2}, new byte[IndexedPicture.PALETTE_BYTES], "sha-s");
        var canvas = new IndexedCanvas();
        canvas.clear(7);
        skipZeroDef.blitFrame(canvas, tinySheet, 0);
        assertThat(canvas.pixelAt(10, 10)).isEqualTo(7);
        skipZeroDef.blitFrame(canvas, tinySheet, 1);
        assertThat(canvas.pixelAt(10, 10)).isEqualTo(0x40 + 2);
        var tooSmallSheet =
                new IndexedPicture(2, 2, new byte[] {9, 9, 9, 9}, new byte[IndexedPicture.PALETTE_BYTES], "sha-s2");
        skipZeroDef.blitFrame(canvas, tooSmallSheet, 1);
        assertThat(canvas.pixelAt(10, 10)).isEqualTo(0x40 + 2);
    }

    @Test
    @DisplayName("AniTrackPlayer steps forward, reverse, mid-flight retarget, looping, and frame lookup cleanly")
    void aniTrackPlayerStepsForwardReverseRetargetLoopingAndFrameLookup() {
        var player = new AniTrackPlayer(5, 2, 0);
        assertThat(player.currentFrame()).isZero();
        assertThat(player.isPlaying()).isFalse();
        assertThat(player.isAtTarget()).isTrue();

        // Forward 0 -> 4 at 2 ticks/frame (8 ticks)
        player.playForward();
        assertThat(player.isPlaying()).isTrue();
        assertThat(player.isAtTarget()).isFalse();
        var forwardFrames = new ArrayList<Integer>();
        for (int t = 0; t < 10 && player.isPlaying(); t++) {
            player.advanceOneTick();
            forwardFrames.add(player.currentFrame());
        }
        assertThat(forwardFrames).containsExactly(0, 1, 1, 2, 2, 3, 3, 4);
        assertThat(player.isPlaying()).isFalse();
        assertThat(player.isAtTarget()).isTrue();

        // Reverse 4 -> 1 then retarget back to 3 mid-flight
        player.playTo(1);
        player.advanceOneTick();
        player.advanceOneTick();
        assertThat(player.currentFrame()).isEqualTo(3);
        player.playTo(4);
        player.advanceOneTick();
        player.advanceOneTick();
        assertThat(player.currentFrame()).isEqualTo(4);
        assertThat(player.isAtTarget()).isTrue();

        // playReverse to 0
        player.playReverse();
        while (player.isPlaying()) {
            player.advanceOneTick();
        }
        assertThat(player.currentFrame()).isZero();

        // playLooping wraps cleanly
        player.jumpTo(3);
        player.playLooping();
        assertThat(player.isPlaying()).isTrue();
        player.advanceOneTick();
        player.advanceOneTick();
        assertThat(player.currentFrame()).isEqualTo(4);
        player.advanceOneTick();
        player.advanceOneTick();
        assertThat(player.currentFrame()).isZero();
        player.stop();
        assertThat(player.isPlaying()).isFalse();

        List<IndexedPicture> dummyFrames = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            dummyFrames.add(new IndexedPicture(
                    1, 1, new byte[] {(byte) i}, new byte[IndexedPicture.PALETTE_BYTES], "sha-" + i));
        }
        var fromList = AniTrackPlayer.forFrames(dummyFrames, 2, 0);
        assertThat(fromList.frameCount()).isEqualTo(5);
        fromList.playForward();
        assertThat(fromList.advanceOneTick()).isFalse();
        assertThat(fromList.advanceOneTick()).isTrue();
        assertThat(fromList.currentFrame()).isEqualTo(1);
        fromList.playTo(1);
        assertThat(fromList.isPlaying()).isFalse();
        assertThat(fromList.advanceOneTick()).isFalse();
        fromList.playForward();
        assertThat(fromList.isPlaying()).isTrue();
        fromList.stop();
        assertThat(fromList.isPlaying()).isFalse();
        assertThat(fromList.advanceOneTick()).isFalse();

        var singleFramePlayer = new AniTrackPlayer(1, 2, 0);
        singleFramePlayer.playLooping();
        assertThat(singleFramePlayer.isPlaying()).isFalse();

        player.jumpTo(4);
        assertThat(player.selectFrame(dummyFrames.subList(0, 2)).indexAt(0, 0)).isEqualTo(1);
        assertThat(player.selectFrame(dummyFrames).indexAt(0, 0)).isEqualTo(4);

        assertThatThrownBy(() -> new AniTrackPlayer(0, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AniTrackPlayer(2, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> player.jumpTo(-1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> player.selectFrame(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "Space Local Bar A1..A9 definitions pin frame 0 at tick 0 and stagger ticksPerFrame and initial delays")
    void spaceLocalBarDefinitionsPinFrameZeroAndStaggerPacing() {
        List<SheetAnimationDef> defs = DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS;
        assertThat(defs).hasSize(9);

        var tracks = defs.stream().map(AnimationTrack::of).toList();
        var delays = new HashSet<Integer>();
        var firstChangeTicks = new HashSet<Integer>();
        for (int i = 0; i < defs.size(); i++) {
            SheetAnimationDef def = defs.get(i);
            assertThat(def.pacing().ticksPerFrame()).isBetween(7, 12);
            assertThat(tracks.get(i).frameIndex()).isZero();
            delays.add(def.pacing().initialDelayTicks());
            firstChangeTicks.add(def.pacing().initialDelayTicks() + def.pacing().ticksPerFrame());
        }
        // Explicitly non-lockstep across A1..A9
        assertThat(delays.size()).isGreaterThanOrEqualTo(6);
        assertThat(firstChangeTicks.size()).isGreaterThanOrEqualTo(7);

        // Verify A2 height fix (24 -> 25) and grid coordinates
        SheetAnimationDef a2 = defs.get(1);
        assertThat(a2.grid().baseX()).isZero();
        assertThat(a2.grid().baseY()).isEqualTo(17);
        assertThat(a2.grid().width()).isEqualTo(24);
        assertThat(a2.grid().height()).isEqualTo(25);
        assertThat(a2.grid().sourceX(13)).isZero();
        assertThat(a2.grid().sourceY(13)).isEqualTo(43);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "MAINA3.PIC decodes across editions with enough width and height for four 21x105 Ship Info door frames")
    void mainA3PictureDecodesAcrossEditionsWithShipInfoDoorFrames(String editionName, Path mediaDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaAdmissionResult admission = MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault());
        assertThat(admission).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) admission).mediaSet();

        var repo = new MediaRoleRepository();
        IndexedPicture mainA3 = repo.readIndexedPicture(admitted, UiScreenPictureAsset.MAINA3);
        assertThat(mainA3.width()).as("%s MAINA3 width", editionName).isGreaterThanOrEqualTo(4 * 21);
        assertThat(mainA3.height()).as("%s MAINA3 height", editionName).isEqualTo(105);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "All opening and colony declarative sheet definitions fit every frame 0..frames-1 inside decoded .PIC media without overlap")
    void allAnimatedSheetDefinitionsFitEveryFrameInsideDecodedPicMedia(String editionName, Path mediaDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaAdmissionResult admission = MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault());
        assertThat(admission).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) admission).mediaSet();

        var repo = new MediaRoleRepository();

        // 1. Space Local Bar KOCSMAAN.PIC (A1..A9, all frames 0..frames-1, disjoint rects, A2 h=25)
        IndexedPicture kocsmaan = repo.readIndexedPicture(admitted, UiScreenPictureAsset.KOCSMAAN);
        List<int[]> occupiedRects = new ArrayList<>();
        for (int idx = 0; idx < DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS.size(); idx++) {
            SheetAnimationDef def = DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS.get(idx);
            SheetAnimationDef.SheetGrid grid = def.grid();
            assertThat(grid.fitsIn(kocsmaan))
                    .as("%s KOCSMAAN A%d fitsIn", editionName, idx + 1)
                    .isTrue();
            for (int f = 0; f < grid.frames(); f++) {
                int sx = grid.sourceX(f);
                int sy = grid.sourceY(f);
                assertThat(sx).isGreaterThanOrEqualTo(0);
                assertThat(sy).isGreaterThanOrEqualTo(0);
                assertThat(sx + grid.width()).isLessThanOrEqualTo(kocsmaan.width());
                assertThat(sy + grid.height()).isLessThanOrEqualTo(kocsmaan.height());
                int[] rect = {sx, sy, grid.width(), grid.height(), idx + 1, f};
                for (int[] prev : occupiedRects) {
                    boolean disjoint = sx >= prev[0] + prev[2]
                            || prev[0] >= sx + grid.width()
                            || sy >= prev[1] + prev[3]
                            || prev[1] >= sy + grid.height();
                    assertThat(disjoint)
                            .as(
                                    "%s KOCSMAAN A%d frame %d overlaps A%d frame %d",
                                    editionName, idx + 1, f, prev[4], prev[5])
                            .isTrue();
                }
                occupiedRects.add(rect);
            }
        }
        SheetAnimationDef a2 = DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS.get(1);
        SheetAnimationDef a6 = DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS.get(5);
        assertThat(a2.grid().sourceY(13) + a2.grid().height())
                .isEqualTo(a6.grid().baseY());

        // 2. Command Room MAINA5.PIC (radar 19x21 + monitor 12x14 with colGap=1), MAINA4.PIC, MAINA2.PIC
        IndexedPicture mainA5 = repo.readIndexedPicture(admitted, UiScreenPictureAsset.MAINA5);
        assertBoundsAllFrames(editionName, "MAINA5 radar", DesktopSceneAnimations.COMMAND_ROOM_RADAR_DEF, mainA5);
        assertBoundsAllFrames(editionName, "MAINA5 monitor", DesktopSceneAnimations.COMMAND_ROOM_MONITOR_DEF, mainA5);
        assertThat(DesktopSceneAnimations.COMMAND_ROOM_MONITOR_DEF.grid().colGap())
                .isEqualTo(1);
        assertThat(DesktopSceneAnimations.COMMAND_ROOM_MONITOR_DEF.grid().width())
                .isEqualTo(12);
        assertThat(DesktopSceneAnimations.COMMAND_ROOM_MONITOR_DEF.grid().height())
                .isEqualTo(14);

        IndexedPicture mainA4 = repo.readIndexedPicture(admitted, UiScreenPictureAsset.MAINA4);
        assertBoundsAllFrames(
                editionName, "MAINA4 builder door", DesktopSceneAnimations.COMMAND_ROOM_BUILDER_DOOR_DEF, mainA4);

        IndexedPicture mainA2 = repo.readIndexedPicture(admitted, UiScreenPictureAsset.MAINA2);
        assertBoundsAllFrames(
                editionName, "MAINA2 commanders door", DesktopSceneAnimations.COMMAND_ROOM_COMMANDERS_DOOR_DEF, mainA2);

        IndexedPicture mainA1 = repo.readIndexedPicture(admitted, UiScreenPictureAsset.MAINA1);
        assertBoundsAllFrames(
                editionName, "MAINA1 info-buy door", DesktopSceneAnimations.COMMAND_ROOM_INFO_BUY_DOOR_DEF, mainA1);

        assertBoundsAllFrames(
                editionName,
                "MAINA4 ship-info door phase 1",
                DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE1_DEF,
                mainA4);

        IndexedPicture mainA3 = repo.readIndexedPicture(admitted, UiScreenPictureAsset.MAINA3);
        assertBoundsAllFrames(
                editionName,
                "MAINA3 ship-info door phase 2",
                DesktopSceneAnimations.COMMAND_ROOM_SHIP_INFO_PHASE2_DEF,
                mainA3);

        // 3. Colony Surface animated terrain atlases FANIM1, FANIM5, FANIM10 + real map tile band bounds
        int verifiedAnimatedMapTiles = 0;
        for (int set : List.of(1, 5, 10)) {
            IndexedPicture felsz = repo.readIndexedPicture(admitted, PlanetPictureAsset.surfaceTiles(set));
            IndexedPicture fanim = repo.readIndexedPicture(admitted, PlanetPictureAsset.surfaceAnimation(set));
            assertThat(fanim.width()).isGreaterThanOrEqualTo(320);
            assertThat(fanim.width() % 16).isZero();
            assertThat(fanim.height()).isGreaterThanOrEqualTo(48);
            int bandHeight = fanim.height() / DesktopSceneAnimations.SURFACE_TERRAIN_FRAMES;
            int tilesPerRow = fanim.width() / 16;
            assertThat(bandHeight).isGreaterThanOrEqualTo(16);
            assertThat(bandHeight * DesktopSceneAnimations.SURFACE_TERRAIN_FRAMES)
                    .isLessThanOrEqualTo(fanim.height());
            int staticTiles = (felsz.width() / 16) * (felsz.height() / 16);
            for (int mapIdx = 0; mapIdx < SurfaceMapAsset.variantCount(set); mapIdx++) {
                var mapAsset = SurfaceMapAsset.of(set, mapIdx);
                PreparedSurfaceMap surfaceMap = repo.readSurfaceMap(admitted, mapAsset);
                for (int r = 0; r < surfaceMap.height(); r++) {
                    for (int c = 0; c < surfaceMap.width(); c++) {
                        int tile = surfaceMap.tileAt(c, r);
                        if (tile < staticTiles) {
                            continue;
                        }
                        int local = tile - staticTiles;
                        int sx = (local % tilesPerRow) * 16;
                        int bandSy = (local / tilesPerRow) * 16;
                        assertThat(sx + 16)
                                .as(
                                        "%s %s (%d,%d) FANIM%d width fit",
                                        editionName, mapAsset.canonicalRelativePath(), c, r, set)
                                .isLessThanOrEqualTo(fanim.width());
                        assertThat(bandSy + 16)
                                .as(
                                        "%s %s (%d,%d) FANIM%d single-band height fit",
                                        editionName, mapAsset.canonicalRelativePath(), c, r, set)
                                .isLessThanOrEqualTo(bandHeight);
                        verifiedAnimatedMapTiles++;
                    }
                }
            }
        }
        assertThat(verifiedAnimatedMapTiles)
                .as("%s expected real surface maps to reference animated FANIM tiles", editionName)
                .isPositive();

        // 4. Disk Operations DISKBR.PIC (flying disc frames, 6 indicator lamps, 4 pressed buttons) & MAIN17.ANI
        IndexedPicture diskBr = repo.readIndexedPicture(admitted, UiScreenPictureAsset.DISKBR);
        assertBoundsAllFrames(editionName, "DISKBR flying disc", DiskOperationsRenderer.DISK_FLYING_DISC_DEF, diskBr);
        int[][] diskBrSubRects = {
            {44, 24, 30, 10},
            {43, 35, 33, 10},
            {115, 25, 47, 6},
            {115, 36, 32, 6},
            {151, 36, 3, 6},
            {157, 36, 5, 6},
            {0, 21, 18, 15},
            {18, 21, 18, 15},
            {0, 36, 36, 14},
            {0, 50, 36, 14}
        };
        for (int[] rect : diskBrSubRects) {
            assertThat(rect[0] + rect[2])
                    .as("%s DISKBR rect %d,%d width", editionName, rect[0], rect[1])
                    .isLessThanOrEqualTo(diskBr.width());
            assertThat(rect[1] + rect[3])
                    .as("%s DISKBR rect %d,%d height", editionName, rect[0], rect[1])
                    .isLessThanOrEqualTo(diskBr.height());
        }
        List<IndexedPicture> main17Frames = repo.readAnimFramesFirstFrame(admitted, CommandRoomAnimAsset.of(17));
        assertThat(main17Frames).hasSize(23);
        for (int f = 0; f < main17Frames.size(); f++) {
            IndexedPicture frame = main17Frames.get(f);
            assertThat(frame.width())
                    .as("%s MAIN17 frame %d width", editionName, f)
                    .isGreaterThanOrEqualTo(100);
            assertThat(frame.height())
                    .as("%s MAIN17 frame %d height", editionName, f)
                    .isGreaterThanOrEqualTo(49);
            assertThat(166 + 100).isLessThanOrEqualTo(IndexedCanvas.WIDTH);
            assertThat(150 + 49).isLessThanOrEqualTo(IndexedCanvas.HEIGHT);
        }
    }

    private static void assertBoundsAllFrames(
            String editionName, String label, SheetAnimationDef def, IndexedPicture pic) {
        SheetAnimationDef.SheetGrid grid = def.grid();
        assertThat(grid.fitsIn(pic)).as("%s %s fitsIn", editionName, label).isTrue();
        for (int f = 0; f < grid.frames(); f++) {
            int sx = grid.sourceX(f);
            int sy = grid.sourceY(f);
            assertThat(sx).isGreaterThanOrEqualTo(0);
            assertThat(sy).isGreaterThanOrEqualTo(0);
            assertThat(sx + grid.width()).isLessThanOrEqualTo(pic.width());
            assertThat(sy + grid.height()).isLessThanOrEqualTo(pic.height());
        }
    }
}
