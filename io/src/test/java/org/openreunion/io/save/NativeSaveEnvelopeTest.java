package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.StrictJsonException;

class NativeSaveEnvelopeTest {
    private static final JsonBudget BUDGET = new JsonBudget(4096, 8, 256, 80, 16);

    @Test
    @DisplayName(
            "Native checksum preserves exact numbers and array order while accepting equivalent escapes and object order")
    void checksCanonicalIntegrity() {
        var payload = Map.of("order", List.of("α", "β"), "revision", 9_007_199_254_740_993L, "sha256", "inside");
        var encoded = NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, BUDGET);
        var wire = new String(encoded, StandardCharsets.UTF_8);
        var decoded = NativeSaveEnvelope.read(encoded, BUDGET);
        assertThat(decoded.payload().requireLong("revision")).isEqualTo(9_007_199_254_740_993L);
        assertThat(decoded.payload().requireString("sha256")).isEqualTo("inside");
        assertThat(wire).startsWith("{\"format\":\"open-reunion-native\",\"formatRevision\":1,\"payload\":");
        assertThat(wire).doesNotEndWith("\n");
        var permuted = """
                {"payload":{"revision":9007199254740993,"sha256":"inside","order":["\\u03b1","\\u03b2"]},
                 "saveKind":"manual", "sha256":"%s", "formatRevision":1,"format":"open-reunion-native"}
                """.formatted(decoded.sha256());
        assertThat(NativeSaveEnvelope.read(bytes(permuted), BUDGET).sha256()).isEqualTo(decoded.sha256());
        assertThatThrownBy(() -> NativeSaveEnvelope.read(bytes(wire.replace("\"α\",\"β\"", "\"β\",\"α\"")), BUDGET))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("checksum");
        assertThatThrownBy(() -> NativeSaveEnvelope.read(bytes(wire.replace("inside", "altered")), BUDGET))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("checksum");
    }

    @Test
    @DisplayName("Native save bytes use unsigned UTF-8 property order, exact integer endpoints and canonical escaping")
    void matchesKnownCanonicalBytesAndDigest() {
        var payload = Map.of(
                "text", "a\"\\\n", "\ue000", Long.MIN_VALUE, "\ud800\udc00", new BigInteger("18446744073709551615"));
        var expected = """
                {"format":"open-reunion-native","formatRevision":1,"payload":{"text":"a\\"\\\\\\u000a","\ue000":-9223372036854775808,"\ud800\udc00":18446744073709551615},"saveKind":"manual","sha256":"b10b4839f18bba405e0e315848fa42588673f89879cb928659115774779ada00"}""";
        assertThat(NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, BUDGET))
                .isEqualTo(bytes(expected));
        assertThatThrownBy(() -> NativeSaveEnvelope.write(
                        NativeSaveEnvelope.Kind.MANUAL,
                        Map.of("value", new BigInteger("-12345678901234567890")),
                        BUDGET))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("20 bytes");
    }

    @Test
    @DisplayName("Envelope checks reject bad versions, kinds, extra members and oversized payload-first input")
    void rejectsInvalidEnvelopesBeforeStateBinding() {
        byte[] encoded = NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.QUICK_SAVE, Map.of("revision", 9), BUDGET);
        var wire = new String(encoded, StandardCharsets.UTF_8);
        assertThatThrownBy(() -> NativeSaveEnvelope.read(bytes(wire.replace("Revision\":1", "Revision\":2")), BUDGET))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("revision");
        assertThatThrownBy(() -> NativeSaveEnvelope.read(bytes(wire.replace("quick-save", "unknown")), BUDGET))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("kind");
        assertThatThrownBy(() -> NativeSaveEnvelope.read(bytes("{\"extra\":0," + wire.substring(1)), BUDGET))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("fields");
        assertThatThrownBy(() -> NativeSaveEnvelope.read(bytes("{\"payload\":" + "[".repeat(12)), BUDGET))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> NativeSaveEnvelope.read(
                        bytes(wire.replace("revision\":9", "revision\":9,\"\\u0072evision\":9")), BUDGET))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName("Native save checksum and output use the same captured payload value")
    void capturesPayloadOnlyOnce() {
        var payload = new CountingPayload();
        byte[] encoded = NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, BUDGET);
        assertThat(payload.reads).isEqualTo(1);
        assertThat(NativeSaveEnvelope.read(encoded, BUDGET).payload().requireInt("revision"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("A payload-first native envelope counts commas and colons at the exact token limit")
    void appliesGrammarTokenBudget() {
        var payload = Map.of("a", List.of(1, 2));
        var encoded = NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, BUDGET);
        var digest = NativeSaveEnvelope.read(encoded, BUDGET).sha256();
        byte[] payloadFirst = bytes("""
                {"payload":{"a":[1,2]},"saveKind":"manual","sha256":"%s",
                "format":"open-reunion-native","formatRevision":1}
                """.formatted(digest));
        assertThat(NativeSaveEnvelope.read(payloadFirst, new JsonBudget(4096, 3, 29, 64, 5))
                        .sha256())
                .isEqualTo(digest);
        assertThatThrownBy(() -> NativeSaveEnvelope.read(payloadFirst, new JsonBudget(4096, 3, 28, 64, 5)))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("token count");
    }

    @Test
    @DisplayName("Native writer counts decoded Unicode scalars and rejects output above its byte budget")
    void appliesScalarAndByteBudgets() {
        String value = "🪐".repeat(64);
        var payload = Map.of("text", value);
        byte[] encoded = NativeSaveEnvelope.write(
                NativeSaveEnvelope.Kind.MANUAL, payload, new JsonBudget(4096, 8, 256, 128, 16));
        var exactBudget = new JsonBudget(encoded.length, 8, 256, 64, 16);
        assertThat(NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, exactBudget))
                .isEqualTo(encoded);
        var smallerBudget = new JsonBudget(encoded.length - 1, 8, 256, 64, 16);
        assertThatThrownBy(() -> NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, smallerBudget))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("byte");
    }

    @Test
    @DisplayName("Native envelope preserves ordered high-count payloads and detects a one-entry budget overflow")
    void roundTripsHighCountPayloadWithinBudget() {
        int entries = 50_000;
        var order = IntStream.rangeClosed(1, entries).boxed().toList();
        var budget = new JsonBudget(512 * 1024, 3, 2 * entries + 30, 64, entries);
        byte[] encoded = NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, Map.of("order", order), budget);
        assertThat(NativeSaveEnvelope.read(encoded, budget)
                        .payload()
                        .bind(OrderedValues.class)
                        .order())
                .containsExactlyElementsOf(order);
        assertThatThrownBy(() -> NativeSaveEnvelope.read(
                        encoded, new JsonBudget(budget.maxBytes(), 3, budget.maxTokens(), 64, entries - 1)))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("entry count");
    }

    record OrderedValues(List<Integer> order) {}

    public static final class CountingPayload {
        private int reads;

        public int getRevision() {
            return ++reads;
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
