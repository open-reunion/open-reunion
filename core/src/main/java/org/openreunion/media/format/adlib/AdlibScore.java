package org.openreunion.media.format.adlib;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable decoded score extracted once from an {@link AdlibTune}, replacing raw pattern byte offsets with typed
 * instrument patches, rows, and sealed cell commands.
 */
final class AdlibScore {
    private static final int INSTRUMENT_SELECT_OPCODE = 0x80;
    private static final int KEY_OFF_NO_OP_NOTE = 0x7F;
    private static final int PATTERN_BREAK_OPCODE = 0x01;
    private static final int BYTES_PER_CELL = 2;

    private final List<FmInstrument> instruments;
    private final List<Pattern> orderSequence;

    private AdlibScore(List<FmInstrument> instruments, List<Pattern> orderSequence) {
        this.instruments = instruments;
        this.orderSequence = orderSequence;
    }

    static AdlibScore fromTune(AdlibTune tune) {
        List<FmInstrument> instruments = new ArrayList<>(AdlibTune.INSTRUMENT_COUNT);
        for (int index = 0; index < AdlibTune.INSTRUMENT_COUNT; index++) {
            instruments.add(FmInstrument.fromTune(tune, index));
        }

        Map<Integer, Pattern> patternCache = new HashMap<>();
        List<Pattern> orderSequence = new ArrayList<>(AdlibTune.ORDER_LIST_CAPACITY);
        for (int orderIndex = 0; orderIndex < AdlibTune.ORDER_LIST_CAPACITY; orderIndex++) {
            int patternNumber = tune.orderAt(orderIndex);
            if (patternNumber == AdlibTune.END_OF_ORDER_LIST) {
                break;
            }
            Pattern pattern = patternCache.computeIfAbsent(patternNumber, number -> decodePattern(tune, number));
            orderSequence.add(pattern);
        }
        return new AdlibScore(List.copyOf(instruments), List.copyOf(orderSequence));
    }

    FmInstrument instrument(int instrumentIndex) {
        return instruments.get(instrumentIndex);
    }

    int orderCount() {
        return orderSequence.size();
    }

    PatternRow rowAt(int orderIndex, int rowIndex) {
        return orderSequence.get(orderIndex).row(rowIndex);
    }

    static CellAction decodeCell(int firstByte, int secondByte) {
        if (firstByte == INSTRUMENT_SELECT_OPCODE) {
            return new CellAction.SelectInstrument(secondByte & 0x7F);
        }
        if (firstByte == 0 && secondByte == 0) {
            return CellAction.NoOp.INSTANCE;
        }
        return new CellAction.VoiceStep(decodeNote(firstByte), decodeEffect(secondByte));
    }

    private static Pattern decodePattern(AdlibTune tune, int patternNumber) {
        int patternBase = AdlibTune.PATTERN_DATA_OFFSET + (patternNumber * AdlibTune.PATTERN_BYTES);
        int rowStride = AdlibTune.CHANNEL_COUNT * BYTES_PER_CELL;
        List<PatternRow> rows = new ArrayList<>(AdlibTune.PATTERN_ROWS);
        for (int rowIndex = 0; rowIndex < AdlibTune.PATTERN_ROWS; rowIndex++) {
            int rowBase = patternBase + (rowIndex * rowStride);
            List<CellAction> cells = new ArrayList<>(AdlibTune.CHANNEL_COUNT);
            for (int channel = 0; channel < AdlibTune.CHANNEL_COUNT; channel++) {
                int cellOffset = rowBase + (channel * BYTES_PER_CELL);
                int firstByte = tune.byteAt(cellOffset);
                int secondByte = tune.byteAt(cellOffset + 1);
                cells.add(decodeCell(firstByte, secondByte));
            }
            rows.add(new PatternRow(List.copyOf(cells)));
        }
        return new Pattern(List.copyOf(rows));
    }

    private static NoteCommand decodeNote(int noteByte) {
        if (noteByte == 0) {
            return NoteCommand.None.INSTANCE;
        }
        if (noteByte == KEY_OFF_NO_OP_NOTE) {
            return NoteCommand.KeyOffNoOp.INSTANCE;
        }
        int frequencyWord = Opl2NotePitch.frequencyWordForNote(noteByte);
        if (frequencyWord == Opl2NotePitch.SILENT_WORD) {
            return NoteCommand.Silence.INSTANCE;
        }
        return new NoteCommand.TriggerPitch(frequencyWord);
    }

    private static EffectCommand decodeEffect(int effectByte) {
        if (effectByte == 0) {
            return EffectCommand.None.INSTANCE;
        }
        if (effectByte == PATTERN_BREAK_OPCODE) {
            return EffectCommand.PatternBreak.INSTANCE;
        }
        int param = effectByte & 0x0F;
        return switch (effectByte >>> 4) {
            case 0x1 -> new EffectCommand.PitchSlide(param + 1);
            case 0x2 -> new EffectCommand.PitchSlide(-(param + 1));
            case 0xA -> new EffectCommand.SetCarrierLevel(param << 2);
            case 0xB -> new EffectCommand.SetModulatorLevel(param << 2);
            case 0xC -> new EffectCommand.SetCombinedLevel(param << 2);
            default -> new EffectCommand.SetSpeed(param + 1);
        };
    }

    private record Pattern(List<PatternRow> rows) {
        PatternRow row(int rowIndex) {
            return rows.get(rowIndex);
        }
    }

    record PatternRow(List<CellAction> cells) {
        CellAction cell(int channelIndex) {
            return cells.get(channelIndex);
        }
    }

    sealed interface CellAction permits CellAction.NoOp, CellAction.SelectInstrument, CellAction.VoiceStep {
        enum NoOp implements CellAction {
            INSTANCE
        }

        record SelectInstrument(int instrumentIndex) implements CellAction {}

        record VoiceStep(NoteCommand note, EffectCommand effect) implements CellAction {}
    }

    sealed interface NoteCommand
            permits NoteCommand.None, NoteCommand.KeyOffNoOp, NoteCommand.Silence, NoteCommand.TriggerPitch {
        enum None implements NoteCommand {
            INSTANCE
        }

        enum KeyOffNoOp implements NoteCommand {
            INSTANCE
        }

        enum Silence implements NoteCommand {
            INSTANCE
        }

        record TriggerPitch(int frequencyWord) implements NoteCommand {}
    }

    sealed interface EffectCommand
            permits EffectCommand.None,
                    EffectCommand.PatternBreak,
                    EffectCommand.PitchSlide,
                    EffectCommand.SetCarrierLevel,
                    EffectCommand.SetModulatorLevel,
                    EffectCommand.SetCombinedLevel,
                    EffectCommand.SetSpeed {
        enum None implements EffectCommand {
            INSTANCE
        }

        enum PatternBreak implements EffectCommand {
            INSTANCE
        }

        record PitchSlide(int lowByteDelta) implements EffectCommand {}

        record SetCarrierLevel(int levelByte) implements EffectCommand {}

        record SetModulatorLevel(int levelByte) implements EffectCommand {}

        record SetCombinedLevel(int levelByte) implements EffectCommand {}

        record SetSpeed(int ticksPerRow) implements EffectCommand {}
    }
}
