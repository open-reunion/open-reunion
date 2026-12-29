package org.openreunion.desktop;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CombatAnimAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.model.GroundUnitType;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;

/**
 * Presentation-side tactical portrait player ({@code WAR/GRWAR/GRANIM1..14.ANI}) rendered inside the ground battle
 * sidebar {@code (3, 52, 58, 79)} on a disposable {@link SplittableRandom} stream with zero gameplay RNG draws.
 */
final class GroundCombatPortraitPlayer {
    static final int BOX_X = 3;
    static final int BOX_Y = 52;
    static final int BOX_W = 58;
    static final int BOX_H = 79;

    private record ClipSpec(int speed, int repeat, GroundUnitType unitA, GroundUnitType unitB) {}

    private static final List<ClipSpec> CLIPS = List.of(
            new ClipSpec(2, 1, GroundUnitType.BATTLE_TANK, GroundUnitType.BATTLE_TANK),
            new ClipSpec(1, 4, GroundUnitType.BATTLE_TANK, GroundUnitType.BATTLE_TANK),
            new ClipSpec(1, 4, GroundUnitType.BATTLE_TANK, GroundUnitType.BATTLE_TANK),
            new ClipSpec(2, 1, GroundUnitType.BATTLE_TANK, GroundUnitType.MISSILE_LAUNCHER),
            new ClipSpec(4, 10, GroundUnitType.BATTLE_TANK, GroundUnitType.BATTLE_TANK),
            new ClipSpec(1, 1, GroundUnitType.MISSILE_LAUNCHER, GroundUnitType.MISSILE_LAUNCHER),
            new ClipSpec(1, 1, GroundUnitType.MISSILE_LAUNCHER, GroundUnitType.MISSILE_LAUNCHER),
            new ClipSpec(1, 1, GroundUnitType.AIRCRAFT, GroundUnitType.AIRCRAFT),
            new ClipSpec(1, 1, GroundUnitType.MISSILE_LAUNCHER, GroundUnitType.MISSILE_LAUNCHER),
            new ClipSpec(1, 1, GroundUnitType.AIRCRAFT, GroundUnitType.MISSILE_LAUNCHER),
            new ClipSpec(1, 1, GroundUnitType.AIRCRAFT, GroundUnitType.AIRCRAFT),
            new ClipSpec(4, 5, GroundUnitType.TROOPER, GroundUnitType.TROOPER),
            new ClipSpec(2, 1, GroundUnitType.TROOPER, GroundUnitType.TROOPER),
            new ClipSpec(2, 2, GroundUnitType.TROOPER, GroundUnitType.TROOPER));

    private final SplittableRandom rng = new SplittableRandom();

    private long activeBattleId = -1L;
    private int clipId;
    private int frameIndex = -1;
    private int delayTicks;
    private int repeatsRemaining;
    private List<IndexedPicture> activeFrames = List.of();

    void syncBattle(PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        if (encounter == null || !encounter.active() || repo == null || mediaSet == null) {
            reset();
            return;
        }
        if (activeBattleId != encounter.battleId()) {
            reset();
            activeBattleId = encounter.battleId();
            startNextClip(encounter, repo, mediaSet);
        }
    }

    void tick(PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        syncBattle(encounter, repo, mediaSet);
        if (activeBattleId < 0L || activeFrames.isEmpty()) {
            return;
        }
        if (delayTicks > 0) {
            delayTicks--;
            return;
        }
        ClipSpec spec = CLIPS.get(clipId - 1);
        delayTicks = spec.speed();
        frameIndex++;
        if (frameIndex >= activeFrames.size()) {
            repeatsRemaining--;
            if (repeatsRemaining <= 0) {
                startNextClip(encounter, repo, mediaSet);
            } else {
                frameIndex = 0;
            }
        }
    }

    void blitToCanvas(IndexedCanvas canvas) {
        if (activeFrames.isEmpty() || frameIndex < 0 || frameIndex >= activeFrames.size()) {
            return;
        }
        IndexedPicture frame = activeFrames.get(frameIndex);
        int w = Math.min(BOX_W, frame.width());
        int h = Math.min(BOX_H, Math.max(0, frame.height() - 1));
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                canvas.setPixel(BOX_X + x, BOX_Y + y, (frame.indexAt(x, y + 1) + 0x40) & 0xFF);
            }
        }
    }

    void reset() {
        activeBattleId = -1L;
        clipId = 0;
        frameIndex = -1;
        delayTicks = 0;
        repeatsRemaining = 0;
        activeFrames = List.of();
    }

    boolean isActiveForBattle(long battleId) {
        return activeBattleId == battleId;
    }

    int currentClipId() {
        return clipId;
    }

    int currentFrameIndex() {
        return frameIndex;
    }

    private void startNextClip(
            PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        clipId = pickEligibleClipId(encounter);
        Optional<CombatAnimAsset> clipAsset = CombatAnimAsset.tryGroundPortrait(clipId)
                .filter(asset -> mediaSet.findMember(asset).isPresent());
        if (clipAsset.isEmpty()) {
            activeFrames = List.of();
            frameIndex = -1;
            return;
        }
        List<IndexedPicture> frames = repo.readAnimFrames(mediaSet, clipAsset.get());
        ClipSpec spec = CLIPS.get(clipId - 1);
        activeFrames = frames;
        frameIndex = frames.isEmpty() ? -1 : 0;
        delayTicks = spec.speed();
        repeatsRemaining = spec.repeat();
    }

    private int pickEligibleClipId(PendingGroundEncounterView encounter) {
        EnumSet<GroundUnitType> present = EnumSet.noneOf(GroundUnitType.class);
        for (GroundUnitView unit : encounter.units()) {
            if (unit.count() > 0) {
                present.add(unit.unitKind());
            }
        }
        int[] eligible = new int[CLIPS.size()];
        int eligibleCount = 0;
        for (int i = 0; i < CLIPS.size(); i++) {
            ClipSpec spec = CLIPS.get(i);
            if (present.contains(spec.unitA()) && present.contains(spec.unitB())) {
                eligible[eligibleCount++] = i + 1;
            }
        }
        if (eligibleCount == 0) {
            return 12 + rng.nextInt(3);
        }
        return eligible[rng.nextInt(eligibleCount)];
    }
}
