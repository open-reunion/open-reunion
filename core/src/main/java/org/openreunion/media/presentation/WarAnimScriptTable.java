package org.openreunion.media.presentation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.media.asset.BinaryDataAsset;

/** Immutable table of the 25 space-battle weapon/explosion cinema scripts decoded from {@code WAR/ANIM/ANIM.DEF}. */
public record WarAnimScriptTable(List<List<Step>> scripts) {
    public static final int SCRIPT_COUNT = 25;
    public static final int STEPS_PER_SCRIPT_SLOTS = 140;
    public static final int STEP_BYTES = 4;
    public static final int SCRIPT_STRIDE_BYTES = STEPS_PER_SCRIPT_SLOTS * STEP_BYTES;
    public static final int EXPECTED_BYTES = SCRIPT_COUNT * SCRIPT_STRIDE_BYTES;

    private static final int MAX_WAR_SOUND_ID = 45;

    /** One timed frame/sound action inside an {@code ANIM.DEF} cinema script. */
    public record Step(int animId, int frameNumber, int soundId, int delayTicks) {
        public Step {
            if (animId < 0 || animId > SCRIPT_COUNT) {
                throw new IllegalArgumentException("animId out of range 0..25: " + animId);
            }
            if (animId == 0 && frameNumber != 0) {
                throw new IllegalArgumentException("Hold step (animId=0) must have frameNumber=0, got " + frameNumber);
            }
            if (animId > 0 && frameNumber < 1) {
                throw new IllegalArgumentException("Sprite step frameNumber must be >= 1, got " + frameNumber);
            }
            if (soundId < 0 || soundId > MAX_WAR_SOUND_ID) {
                throw new IllegalArgumentException("soundId out of range 0..45: " + soundId);
            }
            if (delayTicks < 0 || delayTicks > Byte.MAX_VALUE) {
                throw new IllegalArgumentException("delayTicks out of signed byte range 0..127: " + delayTicks);
            }
        }
    }

    public WarAnimScriptTable {
        Objects.requireNonNull(scripts, "scripts");
        if (scripts.size() != SCRIPT_COUNT) {
            throw new IllegalArgumentException("Expected " + SCRIPT_COUNT + " scripts, got " + scripts.size());
        }
        scripts = scripts.stream().map(List::copyOf).toList();
    }

    /** Parses the 25 fixed-stride {@code 0x230}-byte script blocks terminated by delay sentinel {@code 0xFF}. */
    public static WarAnimScriptTable parse(byte[] rawBytes) {
        Objects.requireNonNull(rawBytes, "rawBytes");
        if (rawBytes.length != EXPECTED_BYTES) {
            throw new IllegalArgumentException(BinaryDataAsset.WAR_ANIM_SCRIPTS.canonicalRelativePath()
                    + " must be exactly "
                    + EXPECTED_BYTES
                    + " bytes, got "
                    + rawBytes.length);
        }
        var parsedScripts = new ArrayList<List<Step>>(SCRIPT_COUNT);
        for (int scriptIndex = 0; scriptIndex < SCRIPT_COUNT; scriptIndex++) {
            int base = scriptIndex * SCRIPT_STRIDE_BYTES;
            var steps = new ArrayList<Step>();
            boolean terminated = false;
            for (int slot = 0; slot < STEPS_PER_SCRIPT_SLOTS; slot++) {
                int off = base + (slot * STEP_BYTES);
                int animId = rawBytes[off] & 0xFF;
                int frame = rawBytes[off + 1] & 0xFF;
                int sound = rawBytes[off + 2] & 0xFF;
                int delay = rawBytes[off + 3] & 0xFF;
                if (delay == 0xFF) {
                    terminated = true;
                    break;
                }
                steps.add(new Step(animId, frame, sound, delay));
            }
            if (!terminated) {
                throw new IllegalArgumentException(
                        "ANIM.DEF script " + (scriptIndex + 1) + " is unterminated within 140 slots");
            }
            parsedScripts.add(List.copyOf(steps));
        }
        return new WarAnimScriptTable(parsedScripts);
    }

    /** Returns the ordered steps for 1-based script number {@code 1..25}. */
    public List<Step> script(int oneBasedScriptNumber) {
        if (oneBasedScriptNumber < 1 || oneBasedScriptNumber > SCRIPT_COUNT) {
            throw new IllegalArgumentException("scriptNumber out of range 1..25: " + oneBasedScriptNumber);
        }
        return scripts.get(oneBasedScriptNumber - 1);
    }
}
