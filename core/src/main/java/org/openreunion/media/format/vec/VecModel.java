package org.openreunion.media.format.vec;

import java.util.List;
import java.util.Objects;

/** Immutable decoded {@code VEC} 3D model file holding one or more structural {@link VecRecord} entries. */
public record VecModel(List<VecRecord> records) {
    public VecModel {
        Objects.requireNonNull(records, "records");
        if (records.isEmpty()) {
            throw new IllegalArgumentException("VecModel must contain at least one record");
        }
        records = List.copyOf(records);
    }
}
