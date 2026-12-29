package org.openreunion.io.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

class StrictJsonAndCanonicalJsonTest {
    record SampleDto(int count, String label, boolean enabled, List<String> tags, Map<String, Integer> scores) {}

    record NullableFieldDto(int count, String optionalNote, List<String> tags) {}

    @Test
    @DisplayName(
            "StrictJson rejects unknown fields, duplicate and Unicode-escaped keys, trailing tokens, explicit nulls, -0, scalar coercions, and unpaired surrogates")
    void rejectsNonStrictJsonConstructs() {
        var valid = StrictJson.readStrict("""
                {"count": 5, "label": "ok", "enabled": true, "tags": ["a"], "scores": {"k": 1}}
                """, SampleDto.class);
        assertThat(valid).isEqualTo(new SampleDto(5, "ok", true, List.of("a"), Map.of("k", 1)));

        List<String> invalidCases = List.of(
                "",
                "   ",
                "{}",
                "true false",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":true} {}",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":true,\"extra\":1}",
                "{\"count\":5,\"count\":6,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":5,\"\\u0063ount\":6,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":-0,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":01,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":1.0,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":1e2,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":\"5\",\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":5,\"label\":123,\"enabled\":true}",
                "{\"count\":5,\"label\":true,\"enabled\":true}",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":\"true\"}",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":1}",
                "{\"count\":null,\"label\":\"ok\",\"enabled\":true}",
                "{\"count\":5,\"label\":null,\"enabled\":true}",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":true,\"tags\":[\"a\",null]}",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":true,\"scores\":{\"k\":null}}",
                "{\"count\":5,\"label\":\"ok\",\"enabled\":true,\"scores\":{\"k\":-0}}",
                "{\"count\":5,\"label\":\"bad\\uD800\",\"enabled\":true}",
                "{\"count\":5,\"label\":\"bad\\uDC00\",\"enabled\":true}");
        for (String payload : invalidCases) {
            if ("{}".equals(payload) || "true false".equals(payload)) {
                continue;
            }
            assertThatThrownBy(() -> StrictJson.readStrict(payload, SampleDto.class))
                    .withFailMessage("Expected StrictJsonException for input: %s", payload)
                    .isInstanceOf(StrictJsonException.class);
        }
        assertThatThrownBy(() -> StrictJson.readStrict("true false", Boolean.class))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> StrictJson.parseObject("[]")).isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "StrictJson enforces UTF-8 strict decoding, rejects BOMs, enforces container/depth/token/string budgets, and distinguishes null policies")
    void enforcesUtf8BomBudgetsAndNullPolicies() {
        byte[] bomPrefixed = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '{', '}'};
        assertThatThrownBy(() -> StrictJson.parseObject(bomPrefixed, JsonBudget.COMMAND_LINE, NullPolicy.FORBID_ALL))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("BOM");

        byte[] invalidUtf8 = new byte[] {'{', '"', 'k', '"', ':', '"', (byte) 0xFF, '"', '}'};
        assertThatThrownBy(() -> StrictJson.parseObject(invalidUtf8, JsonBudget.COMMAND_LINE, NullPolicy.FORBID_ALL))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("UTF-8");

        var tightBudget = new JsonBudget(64, 2, 16, 8, 2);
        assertThat(StrictJson.parseObject("{\"a\":[1,2]}", tightBudget, NullPolicy.FORBID_ALL)
                        .has("a"))
                .isTrue();

        assertThatThrownBy(() -> StrictJson.parseObject("{\"a\":[[1]]}", tightBudget, NullPolicy.FORBID_ALL))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("depth");
        assertThatThrownBy(() -> StrictJson.parseObject("{\"a\":[1,2,3]}", tightBudget, NullPolicy.FORBID_ALL))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("entry count");
        assertThatThrownBy(
                        () -> StrictJson.parseObject("{\"a\":1,\"b\":2,\"c\":3}", tightBudget, NullPolicy.FORBID_ALL))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("entry count");
        assertThatThrownBy(() -> StrictJson.parseObject("{\"long\":\"123456789\"}", tightBudget, NullPolicy.FORBID_ALL))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("string length");

        var envelope =
                StrictJson.parseObject("{\"a\":1,\"b\":2}", new JsonBudget(64, 4, 20, 16, 4), NullPolicy.FORBID_ALL);
        assertThatThrownBy(() -> envelope.enforceBudget(new JsonBudget(64, 4, 20, 16, 1)))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("entry count");

        // NullPolicy.ALLOW_FIELD_NULLS allows object property null while rejecting top-level and array null tokens.
        var nullableObj = StrictJson.parseObject(
                "{\"count\":1,\"optionalNote\":null,\"tags\":[\"ok\"]}",
                JsonBudget.COMMAND_LINE,
                NullPolicy.ALLOW_FIELD_NULLS);
        assertThat(nullableObj.isNull("optionalNote")).isTrue();
        var nullable = nullableObj.bind(NullableFieldDto.class);
        assertThat(nullable).isEqualTo(new NullableFieldDto(1, null, List.of("ok")));
        assertThatThrownBy(() -> StrictJson.parseObject(
                        "{\"count\":1,\"optionalNote\":null,\"tags\":[null]}",
                        JsonBudget.COMMAND_LINE,
                        NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("object property");
        assertThatThrownBy(() -> StrictJson.parseObject(
                        "{\"nested\":[[null]]}", JsonBudget.COMMAND_LINE, NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("object property");
        assertThatThrownBy(() -> StrictJson.parseObject("null", JsonBudget.COMMAND_LINE, NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("object property");
        assertThatThrownBy(() -> StrictJson.readStrict(
                        "null", String.class, JsonBudget.COMMAND_LINE, NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("object property");
        assertThatThrownBy(() -> StrictJson.readStrict(
                        "{\"count\":1,\"optionalNote\":null,\"tags\":[null]}",
                        NullableFieldDto.class,
                        JsonBudget.COMMAND_LINE,
                        NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> StrictJson.parseObject("\uFEFF{\"a\":1}"))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining("BOM");

        var intOverflowObj = StrictJson.parseObject("{\"count\":2147483648,\"tags\":[],\"scores\":{}}");
        assertThatThrownBy(() -> intOverflowObj.bind(SampleDto.class)).isInstanceOf(StrictJsonException.class);
        var longOverflowObj = StrictJson.parseObject("{\"revision\":9223372036854775808}");
        assertThatThrownBy(() -> longOverflowObj.bind(LongHolder.class)).isInstanceOf(StrictJsonException.class);
    }

    record LongHolder(long revision) {}

    @Test
    @DisplayName(
            "ParsedJsonObject supports Jackson-free inspection, binding, canonical SHA-256 exclusion, and writer null omission")
    void inspectsBindsHashesAndWritesWithoutExposingJackson() {
        var parsed = StrictJson.parseObject("""
                {"command": "save", "revision": 42, "enabled": true, "meta": {"tag": "a"}, "sha256": "deadbeef"}
                """);
        assertThat(parsed.requireString("command")).isEqualTo("save");
        assertThat(parsed.requireLong("revision")).isEqualTo(42L);
        assertThat(parsed.requireInt("revision")).isEqualTo(42);
        assertThat(parsed.requireBoolean("enabled")).isTrue();
        assertThat(parsed.requireObject("meta").requireString("tag")).isEqualTo("a");

        String digestWithout = parsed.canonicalSha256Excluding("sha256");
        String expected = StrictJson.parseObject("""
                {"command": "save", "revision": 42, "enabled": true, "meta": {"tag": "a"}}
                """).canonicalSha256();
        assertThat(digestWithout).isEqualTo(expected);
        assertThat(parsed.has("sha256")).isTrue();

        assertThat(StrictJson.writeCompactJson(new NullableFieldDto(3, null, List.of("x"))))
                .isEqualTo("{\"count\":3,\"tags\":[\"x\"]}");

        var withArray = StrictJson.parseObject("""
                {"items": [{"k": "a"}, {"k": "b"}], "notArray": 1, "badArray": [1]}
                """);
        assertThat(withArray.requireObjectList("items"))
                .extracting(item -> item.requireString("k"))
                .containsExactly("a", "b");
        assertThatThrownBy(() -> withArray.requireObjectList("missing")).isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> withArray.requireObjectList("notArray")).isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> withArray.requireObjectList("badArray")).isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "Binary64Hex preserves signed zeroes, subnormals, and extreme finite values while rejecting non-finite or malformed hex")
    void roundTripsAndValidatesBinary64Hex() {
        assertThat(Binary64Hex.encode(0.0)).isEqualTo("0000000000000000");
        assertThat(Binary64Hex.encode(-0.0)).isEqualTo("8000000000000000");
        assertThat(Double.doubleToRawLongBits(Binary64Hex.decode("8000000000000000")))
                .isEqualTo(Double.doubleToRawLongBits(-0.0));
        assertThat(Double.doubleToRawLongBits(Binary64Hex.decode("0000000000000000")))
                .isEqualTo(Double.doubleToRawLongBits(0.0));

        for (double value : new double[] {Double.MIN_VALUE, Double.MAX_VALUE, -12.5, 1.0 / 3.0}) {
            assertThat(Binary64Hex.decode(Binary64Hex.encode(value))).isEqualTo(value);
        }

        assertThatThrownBy(() -> Binary64Hex.encode(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Binary64Hex.encode(Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Binary64Hex.encode(Double.NEGATIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Binary64Hex.decode("800000000000000")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Binary64Hex.decode("800000000000000A")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Binary64Hex.decode("7ff0000000000000")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Binary64Hex.decode("7ff8000000000000")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "CanonicalJson sorts keys by unsigned UTF-8 bytes, escapes U+0000..U+001F cleanly, and streams large SHA-256 identically")
    void enforcesNativeCanonicalEncodingAndStreamingSha256() {
        var obj = JsonNodeFactory.instance.objectNode();
        obj.put("z", 1);
        obj.put("\uD800\uDC00", "supplementary");
        obj.put("\uE000", "bmp-private");
        obj.put("ab", 2);
        obj.put("a", 3);
        obj.put("controls", "\u0000\b\t\n\f\r\u001f\"\\é🚀");
        var arr = obj.putArray("arr");
        arr.add(2);
        arr.add(1);

        String canonical = CanonicalJson.toCanonicalStringNode(obj);
        assertThat(canonical)
                .isEqualTo("{\"a\":3,\"ab\":2,\"arr\":[2,1],"
                        + "\"controls\":\"\\u0000\\u0008\\u0009\\u000a\\u000c\\u000d\\u001f\\\"\\\\é🚀\","
                        + "\"z\":1,\"\uE000\":\"bmp-private\",\"\uD800\uDC00\":\"supplementary\"}");

        byte[] utf8 = CanonicalJson.toCanonicalUtf8Node(obj);
        assertThat(utf8).isEqualTo(canonical.getBytes(StandardCharsets.UTF_8));
        String expectedSha = CanonicalJson.sha256Hex(utf8);
        assertThat(CanonicalJson.sha256HexNode(obj)).isEqualTo(expectedSha);

        var reordered = StrictJson.parseObject("""
                {
                  "\\u0061b": 2,
                  "z": 1,
                  "\\u0061": 3,
                  "arr": [2, 1],
                  "\\ud800\\udc00": "supplementary",
                  "controls": "\\u0000\\b\\t\\n\\f\\r\\u001F\\"\\\\\\u00e9\\ud83d\\ude80",
                  "\\ue000": "bmp-private"
                }
                """);
        assertThat(reordered.canonicalSha256()).isEqualTo(expectedSha);

        var reversedArr = obj.deepCopy();
        reversedArr.putArray("arr").add(1).add(2);
        assertThat(CanonicalJson.sha256HexNode(reversedArr)).isNotEqualTo(expectedSha);

        var withDigest = obj.deepCopy();
        withDigest.put("sha256", expectedSha);
        assertThat(CanonicalJson.sha256HexExcludingField(withDigest, "sha256")).isEqualTo(expectedSha);
        assertThat(withDigest.has("sha256")).isTrue();

        // Streaming DigestSink handles multi-buffer (> 4 KiB) payloads identically to buffered UTF-8 bytes.
        var largeEntries = new ArrayList<String>(400);
        for (int i = 0; i < 400; i++) {
            largeEntries.add("entry-" + i + "-payload");
        }
        byte[] largeUtf8 = CanonicalJson.toCanonicalUtf8(largeEntries);
        assertThat(largeUtf8.length).isGreaterThan(4096);
        assertThat(CanonicalJson.sha256Hex(largeEntries)).isEqualTo(CanonicalJson.sha256Hex(largeUtf8));
    }

    @Test
    @DisplayName("CanonicalJson rejects floating-point numbers and unpaired UTF-16 surrogates")
    void rejectsNonIntegralNumbersAndUnpairedSurrogates() {
        var floatObj = JsonNodeFactory.instance.objectNode().put("x", 1.5);
        assertThatThrownBy(() -> CanonicalJson.toCanonicalUtf8Node(floatObj)).isInstanceOf(StrictJsonException.class);

        var badValue = JsonNodeFactory.instance.objectNode().put("x", "bad\uD800");
        assertThatThrownBy(() -> CanonicalJson.toCanonicalUtf8Node(badValue)).isInstanceOf(StrictJsonException.class);

        var badKey = JsonNodeFactory.instance.objectNode().put("k\uDC00", 1);
        assertThatThrownBy(() -> CanonicalJson.toCanonicalUtf8Node(badKey)).isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName("Canonical UTF-8 survives multiple buffer expansions and enforces the final byte boundary")
    void growingCanonicalBuffer() {
        String text = "é".repeat(10000);
        var value = Map.of("z", text);
        byte[] plain = ("{\"z\":\"" + text + "\"}").getBytes(StandardCharsets.UTF_8);
        assertThat(CanonicalJson.toCanonicalUtf8(value)).isEqualTo(plain);
        byte[] expected = ("{\"digest\":\"" + CanonicalJson.sha256Hex(plain) + "\",\"z\":\"" + text + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        assertThat(CanonicalJson.toCanonicalUtf8WithSha256(value, "digest", expected.length))
                .isEqualTo(expected);
        assertThatThrownBy(() -> CanonicalJson.toCanonicalUtf8WithSha256(value, "digest", expected.length - 1))
                .hasMessage("Canonical JSON exceeds its byte budget");
    }
}
