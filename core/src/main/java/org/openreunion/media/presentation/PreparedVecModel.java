package org.openreunion.media.presentation;

import java.util.List;
import java.util.Objects;
import org.openreunion.media.format.vec.VecModel;
import org.openreunion.media.format.vec.VecRecord;

/**
 * Immutable 3D vector model wrapper exposed at the presentation boundary without leaking {@code media.format.vec} types
 * into desktop code.
 */
public final class PreparedVecModel {
    private final VecModel model;
    private List<VecPart> parts;

    synchronized List<VecPart> solidParts() {
        if (parts == null) {
            parts = model.records().stream().map(VecPart::new).toList();
        }
        return parts;
    }

    PreparedVecModel(VecModel model) {
        this.model = Objects.requireNonNull(model, "model");
    }

    VecModel model() {
        return model;
    }

    public int recordCount() {
        return model.records().size();
    }

    public int totalVertexCount() {
        int total = 0;
        for (VecRecord record : model.records()) {
            total += record.vertexCount();
        }
        return total;
    }

    public int totalEdgeCount() {
        int total = 0;
        for (VecRecord record : model.records()) {
            total += record.edgeCount();
        }
        return total;
    }
}
