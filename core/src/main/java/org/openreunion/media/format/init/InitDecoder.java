package org.openreunion.media.format.init;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** Decodes the active facility records from the original initialisation member. */
public final class InitDecoder {
    private static final int MAX_RECORDS = 1000;
    private static final int RECORD_BYTES = 14;
    public static final int TABLE_BYTES = Short.BYTES + MAX_RECORDS * RECORD_BYTES;

    private InitDecoder() {}

    /** Returns active records in file order, ignoring the space reserved for inactive records. */
    public static List<Facility> decode(byte[] bytes) {
        if (bytes.length != TABLE_BYTES) {
            throw new IllegalArgumentException("Invalid initial facility table length");
        }
        var input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int count = Short.toUnsignedInt(input.getShort());
        if (count > MAX_RECORDS) {
            throw new IllegalArgumentException("Invalid active initial facility count");
        }
        var facilities = new ArrayList<Facility>(count);
        for (int i = 0; i < count; i++) {
            int typeOrdinal = unsignedByte(input);
            var location = new Location(
                    unsignedByte(input),
                    unsignedByte(input),
                    unsignedByte(input),
                    unsignedByte(input),
                    unsignedByte(input));
            int remainingWork = unsignedByte(input);
            int output = unsignedByte(input);
            int power = unsignedByte(input);
            if (power > 1) {
                throw new IllegalArgumentException("Invalid active initial facility power flag");
            }
            var samples = new Samples(
                    remainingWork, output, power == 1, input.getShort(), input.getShort(), unsignedByte(input));
            facilities.add(new Facility(location, typeOrdinal, samples));
        }
        return List.copyOf(facilities);
    }

    private static int unsignedByte(ByteBuffer input) {
        return Byte.toUnsignedInt(input.get());
    }

    /** Source ordinals and tile coordinates before catalogue resolution. */
    public record Location(int systemOrdinal, int planetOrdinal, int moonOrdinal, int column, int row) {}

    /** Retained work, output and operating values with signed word allocations. */
    public record Samples(int remainingWork, int output, boolean powered, int workers, int energy, int working) {}

    /** One active entry, with its source facility ordinal. */
    public record Facility(Location location, int typeOrdinal, Samples samples) {}
}
