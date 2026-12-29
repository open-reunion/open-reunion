package org.openreunion.io.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.io.save.NativeSaveEnvelope;

class StrictJsonBinderTest {
    private enum SampleMode {
        ZEBRA,
        ALPHA,
        MIDDLE
    }

    private record SampleSlug(String value) {
        private static final Pattern SLUG = Pattern.compile("[a-z][a-z0-9]*(?:-[a-z0-9]+)*");

        SampleSlug {
            if (value == null || !SLUG.matcher(value).matches()) {
                throw new IllegalArgumentException("Invalid slug: " + value);
            }
        }

        static Optional<SampleSlug> parse(String raw) {
            if (!SLUG.matcher(raw).matches()) {
                return Optional.empty();
            }
            return Optional.of(new SampleSlug(raw));
        }
    }

    private sealed interface TestRef permits TestRef.Parent, TestRef.Child {
        String token();

        record Parent(String name) implements TestRef {
            @Override
            public String token() {
                return name + ".p1";
            }
        }

        record Child(String name) implements TestRef {
            @Override
            public String token() {
                return name + ".p1.m1";
            }
        }

        static Optional<TestRef> parse(String raw) {
            if (raw.endsWith(".p1")) {
                return Optional.of(new Parent(raw.substring(0, raw.length() - 3)));
            }
            if (raw.endsWith(".p1.m1")) {
                return Optional.of(new Child(raw.substring(0, raw.length() - 6)));
            }
            return Optional.empty();
        }
    }

    private record Payload(
            SampleMode mode,
            SampleSlug slug,
            Map<SampleMode, Integer> counts,
            Map<SampleSlug, SampleMode> bySlug,
            Map<TestRef, String> refs,
            Map<TestRef.Parent, Integer> parents,
            List<SampleMode> modes) {}

    private record OptionalPayload(
            SampleMode mode, SampleSlug slug, List<SampleMode> modes, Map<SampleMode, Integer> m) {}

    private static String wireMode(SampleMode mode) {
        return switch (mode) {
            case ZEBRA -> "zeta-mode";
            case ALPHA -> "alpha-mode";
            case MIDDLE -> "middle-mode";
        };
    }

    private static StrictJsonBinder testBinder() {
        return StrictJsonBinder.builder()
                .withEnum(SampleMode.class, StrictJsonBinderTest::wireMode)
                .withStringType(SampleSlug.class, SampleSlug::value, SampleSlug::parse)
                .withStringType(TestRef.class, TestRef::token, TestRef::parse)
                .withStringType(
                        TestRef.Parent.class,
                        TestRef.Parent::token,
                        raw -> TestRef.parse(raw)
                                .filter(TestRef.Parent.class::isInstance)
                                .map(TestRef.Parent.class::cast))
                .build();
    }

    @Test
    @DisplayName(
            "StrictJsonBinder round-trips enums, string types, and sealed-interface map keys across readStrict, bind, compact, pretty, and canonical helpers")
    void roundTripsValuesAndMapKeys() {
        StrictJsonBinder binder = testBinder();
        var counts = UnmodifiableEnumMap.<SampleMode, Integer>builder(SampleMode.class)
                .put(SampleMode.ZEBRA, 1)
                .put(SampleMode.ALPHA, 2)
                .put(SampleMode.MIDDLE, 3)
                .build();
        var bySlug = new LinkedHashMap<SampleSlug, SampleMode>();
        bySlug.put(new SampleSlug("beta"), SampleMode.ZEBRA);
        bySlug.put(new SampleSlug("alpha"), SampleMode.ALPHA);
        var refs = new LinkedHashMap<TestRef, String>();
        refs.put(new TestRef.Parent("sol"), "parent");
        refs.put(new TestRef.Child("sol"), "child");
        var parents = Map.of(new TestRef.Parent("vega"), 7);
        var payload = new Payload(
                SampleMode.MIDDLE,
                new SampleSlug("test-slug"),
                counts,
                bySlug,
                refs,
                parents,
                List.of(SampleMode.ZEBRA, SampleMode.ALPHA));

        byte[] canonical = binder.toCanonicalUtf8(payload);
        String canonicalText = new String(canonical, StandardCharsets.UTF_8);
        assertThat(canonicalText)
                .contains("\"counts\":{\"alpha-mode\":2,\"middle-mode\":3,\"zeta-mode\":1}")
                .contains("\"bySlug\":{\"alpha\":\"alpha-mode\",\"beta\":\"zeta-mode\"}")
                .contains("\"refs\":{\"sol.p1\":\"parent\",\"sol.p1.m1\":\"child\"}")
                .contains("\"parents\":{\"vega.p1\":7}")
                .contains("\"modes\":[\"zeta-mode\",\"alpha-mode\"]");
        assertThat(binder.sha256Hex(payload)).isEqualTo(CanonicalJson.sha256Hex(canonical));

        String compact = binder.writeCompactJson(payload);
        String pretty = binder.writePrettyJson(payload);
        assertThat(pretty).contains("\n").contains("\"alpha-mode\"");

        assertThat(binder.readStrict(canonicalText, Payload.class)).isEqualTo(payload);
        assertThat(binder.readStrict(canonical, Payload.class, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL))
                .isEqualTo(payload);
        assertThat(binder.readStrict(compact, Payload.class)).isEqualTo(payload);

        ParsedJsonObject parsed = StrictJson.parseObject(canonical, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
        assertThat(binder.bind(parsed, Payload.class)).isEqualTo(payload);
        assertThat(parsed.bind(binder, Payload.class)).isEqualTo(payload);

        // Compare canonical SHA-256 against an equivalent plain string-keyed structure.
        var plainEquivalent = new LinkedHashMap<String, Object>();
        plainEquivalent.put("mode", "middle-mode");
        plainEquivalent.put("slug", "test-slug");
        plainEquivalent.put("counts", Map.of("alpha-mode", 2, "middle-mode", 3, "zeta-mode", 1));
        plainEquivalent.put("bySlug", Map.of("alpha", "alpha-mode", "beta", "zeta-mode"));
        plainEquivalent.put("refs", Map.of("sol.p1", "parent", "sol.p1.m1", "child"));
        plainEquivalent.put("parents", Map.of("vega.p1", 7));
        plainEquivalent.put("modes", List.of("zeta-mode", "alpha-mode"));
        assertThat(canonical).isEqualTo(CanonicalJson.toCanonicalUtf8(plainEquivalent));
        assertThat(binder.sha256Hex(payload)).isEqualTo(CanonicalJson.sha256Hex(plainEquivalent));
    }

    @Test
    @DisplayName(
            "StrictJsonBinder builder rejects null, blank, duplicate, unpaired-surrogate, and unsupported registrations")
    void builderFailsFastOnInvalidRegistrations() {
        assertThatNullPointerException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(null, SampleMode::name));
        assertThatNullPointerException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(SampleMode.class, null));
        assertThatNullPointerException()
                .isThrownBy(
                        () -> StrictJsonBinder.builder().withStringType(null, SampleSlug::value, SampleSlug::parse));
        assertThatNullPointerException()
                .isThrownBy(() -> StrictJsonBinder.builder().withStringType(SampleSlug.class, null, SampleSlug::parse));
        assertThatNullPointerException()
                .isThrownBy(() -> StrictJsonBinder.builder().withStringType(SampleSlug.class, SampleSlug::value, null));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(SampleMode.class, _ -> null))
                .withMessageContaining("non-null and non-blank");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(SampleMode.class, _ -> "   "))
                .withMessageContaining("non-null and non-blank");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(SampleMode.class, _ -> "same"))
                .withMessageContaining("Duplicate wire key");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(SampleMode.class, _ -> "bad\uD800"))
                .withMessageContaining("unpaired UTF-16 surrogate");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder()
                        .withEnum(SampleMode.class, StrictJsonBinderTest::wireMode)
                        .withEnum(SampleMode.class, StrictJsonBinderTest::wireMode))
                .withMessageContaining("Duplicate wire codec registration");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder()
                        .withStringType(SampleSlug.class, SampleSlug::value, SampleSlug::parse)
                        .withStringType(SampleSlug.class, SampleSlug::value, SampleSlug::parse))
                .withMessageContaining("Duplicate wire codec registration");

        @SuppressWarnings({"rawtypes", "unchecked"})
        Class notAnEnum = String.class;
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder().withEnum(notAnEnum, Object::toString));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder().withStringType(String.class, s -> s, Optional::of));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> StrictJsonBinder.builder()
                        .withStringType(Object.class, Object::toString, _ -> Optional.empty()));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        StrictJsonBinder.builder().withStringType(int.class, String::valueOf, _ -> Optional.empty()));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        StrictJsonBinder.builder().withStringType(String[].class, _ -> "x", _ -> Optional.empty()));

        StrictJsonBinder.Builder builder = StrictJsonBinder.builder();
        builder.build();
        assertThatIllegalStateException().isThrownBy(builder::build);
        assertThatIllegalStateException()
                .isThrownBy(() -> builder.withEnum(SampleMode.class, StrictJsonBinderTest::wireMode));
    }

    @ParameterizedTest(name = "rejects invalid mode value {0}")
    @ValueSource(
            strings = {
                "123",
                "1.5",
                "true",
                "false",
                "[]",
                "{}",
                "\"\"",
                "\"ALPHA\"",
                "\"ALPHA-MODE\"",
                "\" alpha-mode\"",
                "\"alpha-mode \"",
                "\"unknown-mode\""
            })
    @DisplayName(
            "StrictJsonBinder rejects coerced scalars, unknown tokens, case mismatches, and padded enum values on readStrict and bind")
    void rejectsNonStringAndInvalidEnumValues(String rawModeToken) {
        StrictJsonBinder binder = testBinder();
        String json = "{\"mode\":" + rawModeToken + ",\"slug\":\"ok\",\"modes\":[],\"m\":{}}";
        assertThatThrownBy(() -> binder.readStrict(json, OptionalPayload.class))
                .isInstanceOf(StrictJsonException.class);
        if (!"1.5".equals(rawModeToken)) {
            ParsedJsonObject parsed = StrictJson.parseObject(json, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
            assertThatThrownBy(() -> binder.bind(parsed, OptionalPayload.class))
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @ParameterizedTest(name = "rejects invalid map key {0}")
    @ValueSource(strings = {"\"\"", "\"ALPHA-MODE\"", "\" alpha-mode\"", "\"alpha-mode \"", "\"unknown\""})
    @DisplayName("StrictJsonBinder rejects unknown, empty, case-mismatched, and padded enum map keys")
    void rejectsInvalidEnumMapKeys(String rawKey) {
        StrictJsonBinder binder = testBinder();
        String json = "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{" + rawKey + ":1}}";
        assertThatThrownBy(() -> binder.readStrict(json, OptionalPayload.class))
                .isInstanceOf(StrictJsonException.class);
        ParsedJsonObject parsed = StrictJson.parseObject(json, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
        assertThatThrownBy(() -> binder.bind(parsed, OptionalPayload.class)).isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "StrictJsonBinder enforces NullPolicy strictly on enum/string values, arrays, and map values while permitting explicit field nulls under ALLOW_FIELD_NULLS")
    void enforcesNullPolicies() {
        StrictJsonBinder binder = testBinder();
        String fieldNullJson = "{\"mode\":null,\"slug\":null,\"modes\":[\"alpha-mode\"],\"m\":{\"alpha-mode\":1}}";
        assertThatThrownBy(() -> binder.readStrict(fieldNullJson, OptionalPayload.class))
                .isInstanceOf(StrictJsonException.class);

        OptionalPayload allowed = binder.readStrict(
                fieldNullJson, OptionalPayload.class, JsonBudget.CATALOGUE, NullPolicy.ALLOW_FIELD_NULLS);
        assertThat(allowed.mode()).isNull();
        assertThat(allowed.slug()).isNull();
        assertThat(allowed.modes()).containsExactly(SampleMode.ALPHA);

        ParsedJsonObject parsedFieldNull =
                StrictJson.parseObject(fieldNullJson, JsonBudget.CATALOGUE, NullPolicy.ALLOW_FIELD_NULLS);
        assertThat(binder.bind(parsedFieldNull, OptionalPayload.class)).isEqualTo(allowed);

        assertThatThrownBy(() -> binder.readStrict(
                        "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[null],\"m\":{}}",
                        OptionalPayload.class,
                        JsonBudget.CATALOGUE,
                        NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class);
        assertThatThrownBy(() -> binder.readStrict(
                        "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{\"alpha-mode\":null}}",
                        OptionalPayload.class,
                        JsonBudget.CATALOGUE,
                        NullPolicy.ALLOW_FIELD_NULLS))
                .isInstanceOf(StrictJsonException.class);
        ParsedJsonObject parsedMapValNull = StrictJson.parseObject(
                "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{\"alpha-mode\":null}}",
                JsonBudget.CATALOGUE,
                NullPolicy.ALLOW_FIELD_NULLS);
        assertThatThrownBy(() -> binder.bind(parsedMapValNull, OptionalPayload.class))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "StrictJsonBinder preserves duplicate-key, Unicode-escape, -0, trailing-token, unknown-field, and BOM rejections")
    void preservesStrictLexicalSecurity() {
        StrictJsonBinder binder = testBinder();
        List<String> invalid = List.of(
                "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{\"alpha-mode\":1,\"alpha-mode\":2}}",
                "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{\"alpha-mode\":1,\"\\u0061lpha-mode\":2}}",
                "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{\"alpha-mode\":-0}}",
                "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{},\"extra\":1}",
                "{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{}} {}",
                "\uFEFF{\"mode\":\"alpha-mode\",\"slug\":\"ok\",\"modes\":[],\"m\":{}}");
        for (String json : invalid) {
            assertThatThrownBy(() -> binder.readStrict(json, OptionalPayload.class))
                    .withFailMessage("Expected StrictJsonException for: %s", json)
                    .isInstanceOf(StrictJsonException.class);
        }
        assertThatThrownBy(() -> binder.readStrict(
                        "{\"mode\":\"alpha-mode\",\"slug\":123,\"modes\":[],\"m\":{}}", OptionalPayload.class))
                .isInstanceOf(StrictJsonException.class);
    }

    @Test
    @DisplayName(
            "NativeSaveEnvelope.write with StrictJsonBinder emits canonical UTF-8 JSON with a verified SHA-256 digest")
    void envelopeWriteWithBinderProducesVerifiedCanonicalBytes() {
        StrictJsonBinder binder = testBinder();
        var counts = UnmodifiableEnumMap.<SampleMode, Integer>builder(SampleMode.class)
                .put(SampleMode.ZEBRA, 9)
                .put(SampleMode.ALPHA, 4)
                .build();
        var payload = Map.of("mode", SampleMode.ZEBRA, "counts", counts, "slug", new SampleSlug("alpha-1"));
        byte[] encoded =
                NativeSaveEnvelope.write(NativeSaveEnvelope.Kind.MANUAL, payload, binder, JsonBudget.CATALOGUE);
        NativeSaveEnvelope.Decoded decoded = NativeSaveEnvelope.read(encoded, JsonBudget.CATALOGUE);
        assertThat(decoded.kind()).isEqualTo(NativeSaveEnvelope.Kind.MANUAL);
        assertThat(decoded.payload().requireString("mode")).isEqualTo("zeta-mode");
        assertThat(decoded.payload().requireString("slug")).isEqualTo("alpha-1");
        assertThat(new String(encoded, StandardCharsets.UTF_8))
                .contains("\"counts\":{\"alpha-mode\":4,\"zeta-mode\":9}");
    }
}
