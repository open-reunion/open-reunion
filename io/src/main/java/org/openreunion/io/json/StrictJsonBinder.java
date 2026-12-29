package org.openreunion.io.json;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.openreunion.collections.UnmodifiableEnumMap;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.KeyDeserializer;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/**
 * Immutable, domain-agnostic JSON binder exposing Jackson-free string-token and enum wire codec registration.
 *
 * <p>Inherits every {@link StrictJson} security and lexical validation guarantee (bounded UTF-8 without BOM, duplicate
 * and Unicode-escaped key rejection, trailing-token rejection, disabled scalar coercions, exact integer parsing, and
 * unpaired surrogate rejection) while keeping all Jackson types strictly encapsulated within
 * {@code org.openreunion.io.json}.
 *
 * <p>Custom string-token deserialisers accept only exact {@code VALUE_STRING} JSON tokens without trimming or case
 * folding, rejecting integers, floats, booleans, arrays, objects, and unrecognised strings with
 * {@link StrictJsonException}. Under {@link NullPolicy#ALLOW_FIELD_NULLS}, optional object properties with explicit
 * JSON {@code null} bind to {@code null}; {@link NullPolicy#FORBID_ALL}, array elements, and map values continue to
 * reject nulls strictly.
 */
public final class StrictJsonBinder {
    private final JsonMapper mapper;
    private final ObjectWriter compactWriter;
    private final ObjectWriter prettyWriter;

    private StrictJsonBinder(JsonMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.compactWriter = mapper.writer();
        this.prettyWriter = mapper.writerWithDefaultPrettyPrinter();
    }

    /** Creates a new builder for assembling an immutable {@link StrictJsonBinder}. */
    public static Builder builder() {
        return new Builder();
    }

    /** Parses {@code json} into {@code type} using {@link JsonBudget#CATALOGUE} and {@link NullPolicy#FORBID_ALL}. */
    public <T> T readStrict(String json, Class<T> type) {
        return readStrict(json, type, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
    }

    /**
     * Parses {@code json} into {@code type} after enforcing {@code budget}, {@code nullPolicy}, and strict lexical
     * checks.
     */
    public <T> T readStrict(String json, Class<T> type, JsonBudget budget, NullPolicy nullPolicy) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(nullPolicy, "nullPolicy");
        int utf8Bytes = StrictJson.countBoundedUtf8Bytes(json, budget.maxBytes());
        StrictJson.validateLexicalTokens(json, utf8Bytes, budget, nullPolicy);
        return StrictJson.bindFromString(mapper, json, type);
    }

    /**
     * Decodes {@code utf8Bytes} strictly (rejecting invalid UTF-8 and BOMs) and parses into {@code type} within
     * {@code budget} and {@code nullPolicy}.
     */
    public <T> T readStrict(byte[] utf8Bytes, Class<T> type, JsonBudget budget, NullPolicy nullPolicy) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(nullPolicy, "nullPolicy");
        String json = StrictJson.decodeUtf8Strict(utf8Bytes, budget.maxBytes());
        StrictJson.validateLexicalTokens(json, utf8Bytes.length, budget, nullPolicy);
        return StrictJson.bindFromString(mapper, json, type);
    }

    /** Converts a previously parsed {@link ParsedJsonObject} into {@code type} using this binder's wire codecs. */
    public <T> T bind(ParsedJsonObject object, Class<T> type) {
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(type, "type");
        try {
            return mapper.treeToValue(object.rootNode(), type);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException("Strict JSON conversion failed: " + ex.getMessage(), ex);
        }
    }

    /** Serialises {@code value} as a compact single-line JSON string, omitting null fields and map entries. */
    public String writeCompactJson(Object value) {
        return StrictJson.writeWith(compactWriter, value);
    }

    /** Serialises {@code value} as pretty-printed JSON, omitting null fields and map entries. */
    public String writePrettyJson(Object value) {
        return StrictJson.writeWith(prettyWriter, value);
    }

    /** Serialises {@code value} to canonical UTF-8 JSON bytes with no BOM or trailing newline. */
    public byte[] toCanonicalUtf8(Object value) {
        return CanonicalJson.toCanonicalUtf8Node(StrictJson.valueToTree(mapper, value));
    }

    /**
     * Converts {@code value} once, adds its canonical SHA-256 hex digest under {@code digestField}, and writes the
     * resulting canonical UTF-8 bytes within {@code maxBytes}.
     */
    public byte[] toCanonicalUtf8WithSha256(Object value, String digestField, int maxBytes) {
        return CanonicalJson.toCanonicalUtf8WithSha256(mapper, value, digestField, maxBytes);
    }

    /** Computes the 64-character lowercase SHA-256 hex digest of {@code value}'s canonical UTF-8 encoding. */
    public String sha256Hex(Object value) {
        return CanonicalJson.sha256HexNode(StrictJson.valueToTree(mapper, value));
    }

    /** Mutable builder for registering exact string-token and enum wire codecs. */
    public static final class Builder {
        private final Set<Class<?>> registeredTypes = new HashSet<>();
        private final SimpleModule module = new SimpleModule("OpenReunionWireCodecs");
        private boolean built;

        private Builder() {}

        /**
         * Registers exact value and map-key codecs for a string-encoded domain type.
         *
         * <p>The {@code fromWire} function must be exact, case-sensitive, and injective so duplicate JSON map keys
         * cannot collapse into a single key.
         */
        public <T> Builder withStringType(
                Class<T> type, Function<T, String> toWire, Function<String, Optional<T>> fromWire) {
            ensureNotBuilt();
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(toWire, "toWire");
            Objects.requireNonNull(fromWire, "fromWire");
            if (type.isPrimitive() || type.isArray() || type == String.class || type == Object.class) {
                throw new IllegalArgumentException("Unsupported custom string type: " + type.getName());
            }
            if (!registeredTypes.add(type)) {
                throw new IllegalArgumentException("Duplicate wire codec registration for type: " + type.getName());
            }
            registerStringCodec(module, type, toWire, fromWire);
            return this;
        }

        /**
         * Registers exact value and map-key codecs for an enum using an explicit {@code toWire} mapping.
         *
         * <p>Evaluates every enum constant eagerly and fails fast if any wire token is null, blank, contains an
         * unpaired UTF-16 surrogate, or duplicates another constant's wire token.
         */
        public <E extends Enum<E>> Builder withEnum(Class<E> enumType, Function<E, String> toWire) {
            ensureNotBuilt();
            Objects.requireNonNull(enumType, "enumType");
            Objects.requireNonNull(toWire, "toWire");
            if (!enumType.isEnum()) {
                throw new IllegalArgumentException("Expected enum type, got: " + enumType.getName());
            }
            E[] constants = enumType.getEnumConstants();
            var forwardBuilder = UnmodifiableEnumMap.<E, String>builder(enumType);
            var reverse = new HashMap<String, E>(constants.length * 2);
            for (E constant : constants) {
                String wire = toWire.apply(constant);
                if (wire == null || wire.isBlank()) {
                    throw new IllegalArgumentException("Wire key for "
                            + enumType.getSimpleName()
                            + "."
                            + constant.name()
                            + " must be non-null and non-blank");
                }
                try {
                    StrictJson.validateNoUnpairedSurrogates(wire);
                } catch (StrictJsonException ex) {
                    throw new IllegalArgumentException(
                            "Wire key for "
                                    + enumType.getSimpleName()
                                    + "."
                                    + constant.name()
                                    + " contains an unpaired UTF-16 surrogate",
                            ex);
                }
                E previous = reverse.put(wire, constant);
                if (previous != null) {
                    throw new IllegalArgumentException("Duplicate wire key '"
                            + wire
                            + "' for "
                            + enumType.getSimpleName()
                            + " ("
                            + previous.name()
                            + " and "
                            + constant.name()
                            + ")");
                }
                forwardBuilder.put(constant, wire);
            }
            Map<E, String> forward = forwardBuilder.build();
            Map<String, E> byWire = Map.copyOf(reverse);
            return withStringType(enumType, forward::get, token -> Optional.ofNullable(byWire.get(token)));
        }

        /** Constructs the immutable {@link StrictJsonBinder}. */
        public StrictJsonBinder build() {
            ensureNotBuilt();
            built = true;
            JsonMapper mapper =
                    StrictJson.strictMapperBuilder().addModule(module).build();
            return new StrictJsonBinder(mapper);
        }

        private void ensureNotBuilt() {
            if (built) {
                throw new IllegalStateException("StrictJsonBinder.Builder has already been built");
            }
        }
    }

    private static <T> void registerStringCodec(
            SimpleModule module, Class<T> type, Function<T, String> toWire, Function<String, Optional<T>> fromWire) {
        module.addSerializer(type, new ValueSerializer<>() {
            @Override
            public void serialize(T value, JsonGenerator gen, SerializationContext ctxt) throws JacksonException {
                gen.writeString(encodeWireString(type, toWire, value));
            }
        });
        module.addKeySerializer(type, new ValueSerializer<>() {
            @Override
            public void serialize(T value, JsonGenerator gen, SerializationContext ctxt) throws JacksonException {
                gen.writeName(encodeWireString(type, toWire, value));
            }
        });
        module.addDeserializer(type, new ValueDeserializer<>() {
            @Override
            public T deserialize(JsonParser parser, DeserializationContext ctxt) throws JacksonException {
                if (parser.currentToken() != JsonToken.VALUE_STRING) {
                    throw new StrictJsonException(
                            "Expected JSON string for " + type.getSimpleName() + ", got " + parser.currentToken());
                }
                return decodeWireString(type, fromWire, parser.getString());
            }
        });
        module.addKeyDeserializer(type, new KeyDeserializer() {
            @Override
            public Object deserializeKey(String key, DeserializationContext ctxt) throws JacksonException {
                if (key == null) {
                    throw new StrictJsonException("Null map key is not permitted for " + type.getSimpleName());
                }
                return decodeWireString(type, fromWire, key);
            }
        });
    }

    private static <T> String encodeWireString(Class<T> type, Function<T, String> toWire, T value) {
        String wire = toWire.apply(value);
        if (wire == null) {
            throw new StrictJsonException("Wire encoder returned null for " + type.getSimpleName());
        }
        StrictJson.validateNoUnpairedSurrogates(wire);
        return wire;
    }

    private static <T> T decodeWireString(Class<T> type, Function<String, Optional<T>> fromWire, String raw) {
        if (raw == null) {
            throw new StrictJsonException("Null wire token is not permitted for " + type.getSimpleName());
        }
        Optional<T> decoded = fromWire.apply(raw);
        if (decoded == null || decoded.isEmpty()) {
            throw new StrictJsonException("Unsupported " + type.getSimpleName() + " wire token: '" + raw + "'");
        }
        return decoded.get();
    }
}
