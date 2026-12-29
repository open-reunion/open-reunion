package org.openreunion.io.save;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.openreunion.io.json.CanonicalJson;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonBinder;
import org.openreunion.io.json.StrictJsonException;

/** Encodes and integrity-checks the closed native save envelope before semantic state admission. */
public final class NativeSaveEnvelope {
    private static final String FORMAT = "open-reunion-native";
    private static final int REVISION = 1;
    private static final String DIGEST = "sha256";
    private static final Set<String> FIELDS = Set.of("format", "formatRevision", "saveKind", "payload", DIGEST);
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    private NativeSaveEnvelope() {}

    /** Distinguishes manual and rolling capture modes on disk. */
    public enum Kind {
        MANUAL("manual"),
        AUTOSAVE("autosave"),
        QUICK_SAVE("quick-save");

        private final String wireName;

        Kind(String wireName) {
            this.wireName = wireName;
        }

        private static Kind parse(String token) {
            for (var kind : values()) {
                if (kind.wireName.equals(token)) {
                    return kind;
                }
            }
            throw new StrictJsonException("Unsupported save kind");
        }
    }

    /** Integrity-checked representation. The campaign payload still needs detached semantic validation. */
    public record Decoded(Kind kind, ParsedJsonObject payload, String sha256) {}

    /** Serialises a caller-validated payload and computes its canonical envelope digest. */
    public static byte[] write(Kind kind, Object payload, JsonBudget budget) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(budget, "budget");
        var envelope = envelopeMap(kind, payload);
        byte[] bytes = CanonicalJson.toCanonicalUtf8WithSha256(envelope, DIGEST, budget.maxBytes());
        read(bytes, budget);
        return bytes;
    }

    /** Serialises a caller-validated payload with {@code binder} and computes its canonical envelope digest. */
    public static byte[] write(Kind kind, Object payload, StrictJsonBinder binder, JsonBudget budget) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(binder, "binder");
        Objects.requireNonNull(budget, "budget");
        var envelope = envelopeMap(kind, payload);
        byte[] bytes = binder.toCanonicalUtf8WithSha256(envelope, DIGEST, budget.maxBytes());
        read(bytes, budget);
        return bytes;
    }

    private static LinkedHashMap<String, Object> envelopeMap(Kind kind, Object payload) {
        var envelope = new LinkedHashMap<String, Object>();
        envelope.put("format", FORMAT);
        envelope.put("formatRevision", REVISION);
        envelope.put("saveKind", kind.wireName);
        envelope.put("payload", payload);
        return envelope;
    }

    /** Applies the supplied union budget before interpreting the envelope or any payload field. */
    public static Decoded read(byte[] bytes, JsonBudget budget) {
        var envelope = StrictJson.parseObject(bytes, budget, NullPolicy.ALLOW_FIELD_NULLS);
        envelope.requireFields(FIELDS);
        if (!FORMAT.equals(envelope.requireString("format"))) {
            throw new StrictJsonException("Unsupported save format");
        }
        if (envelope.requireInt("formatRevision") != REVISION) {
            throw new StrictJsonException("Unsupported save format revision");
        }
        Kind kind = Kind.parse(envelope.requireString("saveKind"));
        var payload = envelope.requireObject("payload");
        String digest = envelope.requireString(DIGEST);
        if (!SHA256.matcher(digest).matches() || !digest.equals(envelope.canonicalSha256Excluding(DIGEST))) {
            throw new StrictJsonException("Native save checksum mismatch");
        }
        return new Decoded(kind, payload, digest);
    }
}
