package org.openreunion.session.projection;

import java.util.Objects;
import java.util.OptionalInt;
import org.openreunion.i18n.LocalisedText;

/** Player-visible entry in the Messages Log ordered oldest to newest. */
public record MessageLogEntryView(
        int year,
        int month,
        int day,
        int hour,
        String kind,
        String bodyId,
        String subjectId,
        LocalisedText detail,
        int messageLine) {

    public MessageLogEntryView {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(detail, "detail");
        if (messageLine < 0) {
            throw new IllegalArgumentException("messageLine cannot be negative: " + messageLine);
        }
        if ("MESSAGE_LINE".equals(kind) && messageLine < 1) {
            throw new IllegalArgumentException("MESSAGE_LINE entry requires positive messageLine, got " + messageLine);
        }
        if (!"MESSAGE_LINE".equals(kind) && messageLine != 0) {
            throw new IllegalArgumentException("Non-MESSAGE_LINE entry must have messageLine == 0, got " + messageLine);
        }
    }

    /** Returns the 1-based {@code MESSAGES.TXT} line number when this entry carries one. */
    public OptionalInt messageLineNumber() {
        return messageLine >= 1 ? OptionalInt.of(messageLine) : OptionalInt.empty();
    }
}
