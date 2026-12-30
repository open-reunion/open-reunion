package org.openreunion.io.json;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.type.LogicalType;

/**
 * Single domain-agnostic strict JSON parser, writer, and pre-allocation lexical validator.
 *
 * <p>Owns the shared immutable Jackson 3 {@code JsonMapper} configuration (reused by {@link StrictJsonBinder}) and
 * never exposes Jackson types outside {@code org.openreunion.io.json}. Enforces bounded UTF-8 without BOM,
 * closed-schema deserialisation, duplicate and Unicode-escaped key rejection, trailing-token rejection, disabled scalar
 * coercions, canonical integer lexemes (rejecting {@code -0}), unpaired surrogate rejection, and configurable
 * null/resource budgets.
 */
public final class StrictJson {
    private static final int MAX_INTEGER_BYTES = 20;
    private static final int FACTORY_MAX_DOC_BYTES = Math.max(256 * 1024 * 1024, JsonBudget.NATIVE_SAVE.maxBytes());
    private static final int FACTORY_MAX_NESTING_DEPTH = 64;
    private static final int FACTORY_MAX_STRING_CHARS = 65_536;
    private static final int FACTORY_MAX_NAME_BYTES = 256;
    private static final int FACTORY_MAX_NUMBER_CHARS = 25;

    private static final JsonMapper MAPPER = strictMapperBuilder().build();
    private static final ObjectWriter COMPACT_WRITER = MAPPER.writer();
    private static final ObjectWriter PRETTY_WRITER = MAPPER.writerWithDefaultPrettyPrinter();

    private StrictJson() {}

    /**
     * Decodes {@code utf8Bytes} strictly within {@code maxBytes}, rejecting UTF-8 BOMs and malformed byte sequences.
     */
    public static String decodeUtf8Strict(byte[] utf8Bytes, int maxBytes) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }
        if (utf8Bytes.length > maxBytes) {
            throw new StrictJsonException("JSON byte length " + utf8Bytes.length + " exceeds budget " + maxBytes);
        }
        if (utf8Bytes.length >= 3
                && utf8Bytes[0] == (byte) 0xEF
                && utf8Bytes[1] == (byte) 0xBB
                && utf8Bytes[2] == (byte) 0xBF) {
            throw new StrictJsonException("UTF-8 BOM is not permitted in strict JSON input");
        }
        var decoder = StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(utf8Bytes)).toString();
        } catch (CharacterCodingException ex) {
            throw new StrictJsonException("Invalid UTF-8 byte sequence in JSON input", ex);
        }
    }

    /** Parses {@code json} into {@code type} using {@link JsonBudget#CATALOGUE} and {@link NullPolicy#FORBID_ALL}. */
    public static <T> T readStrict(String json, Class<T> type) {
        return readStrict(json, type, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
    }

    /**
     * Parses {@code json} into {@code type} after enforcing {@code budget}, {@code nullPolicy}, and strict lexical
     * checks.
     */
    public static <T> T readStrict(String json, Class<T> type, JsonBudget budget, NullPolicy nullPolicy) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(nullPolicy, "nullPolicy");
        int utf8Bytes = countBoundedUtf8Bytes(json, budget.maxBytes());
        validateLexicalTokens(json, utf8Bytes, budget, nullPolicy);
        return bindFromString(MAPPER, json, type);
    }

    /**
     * Decodes {@code utf8Bytes} strictly (rejecting invalid UTF-8 and BOMs) and parses into {@code type} within
     * {@code budget} and {@code nullPolicy}.
     */
    public static <T> T readStrict(byte[] utf8Bytes, Class<T> type, JsonBudget budget, NullPolicy nullPolicy) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(nullPolicy, "nullPolicy");
        String json = decodeUtf8Strict(utf8Bytes, budget.maxBytes());
        validateLexicalTokens(json, utf8Bytes.length, budget, nullPolicy);
        return bindFromString(MAPPER, json, type);
    }

    /**
     * Parses {@code json} into an opaque {@link ParsedJsonObject} using {@link JsonBudget#CATALOGUE} and
     * {@link NullPolicy#FORBID_ALL}.
     */
    public static ParsedJsonObject parseObject(String json) {
        return parseObject(json, JsonBudget.CATALOGUE, NullPolicy.FORBID_ALL);
    }

    /** Parses {@code json} into an opaque {@link ParsedJsonObject} within {@code budget} and {@code nullPolicy}. */
    public static ParsedJsonObject parseObject(String json, JsonBudget budget, NullPolicy nullPolicy) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(nullPolicy, "nullPolicy");
        int utf8Bytes = countBoundedUtf8Bytes(json, budget.maxBytes());
        return parseValidatedObject(json, utf8Bytes, budget, nullPolicy);
    }

    /**
     * Decodes {@code utf8Bytes} strictly (rejecting invalid UTF-8 and BOMs) and parses into an opaque
     * {@link ParsedJsonObject} within {@code budget} and {@code nullPolicy}.
     */
    public static ParsedJsonObject parseObject(byte[] utf8Bytes, JsonBudget budget, NullPolicy nullPolicy) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(nullPolicy, "nullPolicy");
        String json = decodeUtf8Strict(utf8Bytes, budget.maxBytes());
        return parseValidatedObject(json, utf8Bytes.length, budget, nullPolicy);
    }

    /** Serialises {@code value} as a compact single-line JSON string, omitting null fields and map entries. */
    public static String writeCompactJson(Object value) {
        return writeWith(COMPACT_WRITER, value);
    }

    /** Serialises {@code value} as pretty-printed JSON, omitting null fields and map entries. */
    public static String writePrettyJson(Object value) {
        return writeWith(PRETTY_WRITER, value);
    }

    static String writeWith(ObjectWriter writer, Object value) {
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(value, "value");
        try {
            return writer.writeValueAsString(value);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException("Strict JSON serialisation failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Returns {@code true} when {@code text} matches the exact base-10 integer grammar {@code 0} or
     * {@code -?[1-9][0-9]*}.
     */
    public static boolean isCanonicalIntegerLexeme(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if ("0".equals(text)) {
            return true;
        }
        int index = 0;
        if (text.charAt(0) == '-') {
            if (text.length() == 1) {
                return false;
            }
            index = 1;
        }
        char firstDigit = text.charAt(index);
        if (firstDigit < '1' || firstDigit > '9') {
            return false;
        }
        for (int i = index + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    /** Throws {@link StrictJsonException} if {@code text} contains an unpaired high or low UTF-16 surrogate. */
    public static void validateNoUnpairedSurrogates(String text) {
        countUnicodeScalars(text);
    }

    private static int countUnicodeScalars(String text) {
        Objects.requireNonNull(text, "text");
        int len = text.length();
        int scalars = 0;
        for (int i = 0; i < len; i++) {
            scalars++;
            char c = text.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= len || !Character.isLowSurrogate(text.charAt(i + 1))) {
                    throw new StrictJsonException("Unpaired high UTF-16 surrogate in JSON string");
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                throw new StrictJsonException("Unpaired low UTF-16 surrogate in JSON string");
            }
        }
        return scalars;
    }

    /** Returns a sentinel object that serialises as explicit JSON {@code null} inside map properties. */
    public static Object explicitJsonNull() {
        return MAPPER.nullNode();
    }

    static JsonMapper internalMapper() {
        return MAPPER;
    }

    static JsonNode valueToTree(Object value) {
        return valueToTree(MAPPER, value);
    }

    static JsonNode valueToTree(JsonMapper mapper, Object value) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(value, "value");
        try {
            return mapper.valueToTree(value);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException(
                    "Strict JSON tree conversion failed: " + ex.getMessage(),
                    conciseJacksonMessage("Strict JSON tree conversion failed", ex),
                    ex);
        }
    }

    private static ParsedJsonObject parseValidatedObject(
            String json, int utf8Bytes, JsonBudget budget, NullPolicy nullPolicy) {
        var metrics = validateLexicalTokens(json, utf8Bytes, budget, nullPolicy);
        JsonNode tree;
        try {
            tree = MAPPER.readTree(json);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException(
                    "Malformed JSON: " + ex.getMessage(), conciseJacksonMessage("Malformed JSON", ex), ex);
        }
        if (!(tree instanceof ObjectNode objectNode)) {
            throw new StrictJsonException("Top-level JSON value must be an object");
        }
        return new ParsedJsonObject(objectNode, metrics);
    }

    static <T> T bindFromString(JsonMapper mapper, String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException(
                    "Strict JSON decode failed: " + ex.getMessage(),
                    conciseJacksonMessage("Strict JSON decode failed", ex),
                    ex);
        }
    }

    private static String conciseJacksonMessage(String prefix, RuntimeException ex) {
        String detail = ex instanceof JacksonException je ? je.getOriginalMessage() : ex.getMessage();
        if (detail == null || detail.isBlank()) {
            return prefix;
        }
        String singleLine = detail.trim();
        int newlineIdx = singleLine.indexOf('\n');
        int crIdx = singleLine.indexOf('\r');
        int lineEnd = singleLine.length();
        if (newlineIdx >= 0) {
            lineEnd = Math.min(lineEnd, newlineIdx);
        }
        if (crIdx >= 0) {
            lineEnd = Math.min(lineEnd, crIdx);
        }
        singleLine = singleLine.substring(0, lineEnd).trim();
        int classIdx = singleLine.indexOf(" (class ");
        if (classIdx > 0) {
            singleLine = singleLine.substring(0, classIdx).trim();
        }
        int locIdx = singleLine.indexOf(" at [");
        if (locIdx > 0) {
            singleLine = singleLine.substring(0, locIdx).trim();
        }
        return singleLine.isEmpty() ? prefix : prefix + ": " + singleLine;
    }

    static int countBoundedUtf8Bytes(String text, int maxBytes) {
        int len = text.length();
        if (len > 0 && text.charAt(0) == '\uFEFF') {
            throw new StrictJsonException("Unicode BOM is not permitted in strict JSON input");
        }
        if (len > maxBytes) {
            throw new StrictJsonException("JSON document length exceeds budget " + maxBytes);
        }
        long utf8Bytes = 0;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c < 0x80) {
                utf8Bytes += 1;
            } else if (c < 0x800) {
                utf8Bytes += 2;
            } else if (Character.isHighSurrogate(c)) {
                if (i + 1 >= len || !Character.isLowSurrogate(text.charAt(i + 1))) {
                    throw new StrictJsonException("Unpaired high UTF-16 surrogate in JSON input");
                }
                i++;
                utf8Bytes += 4;
            } else if (Character.isLowSurrogate(c)) {
                throw new StrictJsonException("Unpaired low UTF-16 surrogate in JSON input");
            } else {
                utf8Bytes += 3;
            }
            if (utf8Bytes > maxBytes) {
                throw new StrictJsonException("JSON document byte size exceeds budget " + maxBytes);
            }
        }
        return (int) utf8Bytes;
    }

    static JsonBudget.LexicalMetrics validateLexicalTokens(
            String json, int utf8Bytes, JsonBudget budget, NullPolicy nullPolicy) {
        int maxDepthAllowed = Math.min(budget.maxDepth(), FACTORY_MAX_NESTING_DEPTH);
        boolean[] isObjectStack = new boolean[maxDepthAllowed];
        int[] entryCountStack = new int[maxDepthAllowed];
        int depth = 0;
        int maxObservedDepth = 0;
        long tokens = 0;
        int maxObservedStringChars = 0;
        int maxObservedContainerEntries = 0;
        boolean completedRoot = false;

        try (JsonParser parser = MAPPER.createParser(json)) {
            JsonToken token;
            while ((token = parser.nextToken()) != null) {
                if (completedRoot) {
                    throw new StrictJsonException("Trailing token after top-level JSON value");
                }
                tokens++;
                boolean startsContainer = token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY;
                boolean property = token == JsonToken.PROPERTY_NAME;
                boolean arrayValue =
                        depth > 0 && !isObjectStack[depth - 1] && (startsContainer || token.isScalarValue());
                if (property || arrayValue) {
                    int entries = ++entryCountStack[depth - 1];
                    if (entries > budget.maxContainerEntries()) {
                        throw new StrictJsonException(
                                "JSON container entry count exceeds budget " + budget.maxContainerEntries());
                    }
                    maxObservedContainerEntries = Math.max(maxObservedContainerEntries, entries);
                    if (entries > 1) {
                        tokens++; // Comma separating this entry from the previous one.
                    }
                    if (property) {
                        tokens++; // Colon separating the property name from its value.
                    }
                }
                if (tokens > budget.maxTokens()) {
                    throw new StrictJsonException("JSON token count exceeds budget " + budget.maxTokens());
                }

                switch (token) {
                    case START_OBJECT, START_ARRAY -> {
                        if (depth >= maxDepthAllowed) {
                            throw new StrictJsonException("JSON nesting depth exceeds budget " + maxDepthAllowed);
                        }
                        isObjectStack[depth] = token == JsonToken.START_OBJECT;
                        entryCountStack[depth] = 0;
                        depth++;
                        maxObservedDepth = Math.max(maxObservedDepth, depth);
                    }
                    case END_OBJECT, END_ARRAY -> depth--;
                    case PROPERTY_NAME, VALUE_STRING -> {
                        int length = countUnicodeScalars(parser.getString());
                        if (length > budget.maxStringChars()) {
                            throw new StrictJsonException(
                                    "JSON string length " + length + " exceeds budget " + budget.maxStringChars());
                        }
                        maxObservedStringChars = Math.max(maxObservedStringChars, length);
                    }
                    case VALUE_NULL -> {
                        if (nullPolicy == NullPolicy.FORBID_ALL) {
                            throw new StrictJsonException("Explicit JSON null is not permitted");
                        }
                        if (depth == 0 || !isObjectStack[depth - 1]) {
                            throw new StrictJsonException(
                                    "Explicit JSON null is only permitted as an object property value");
                        }
                    }
                    case VALUE_NUMBER_INT -> {
                        String raw = parser.getString();
                        if (!isCanonicalIntegerLexeme(raw)) {
                            throw new StrictJsonException("Non-canonical integer token is not permitted: " + raw);
                        }
                        if (raw.length() > MAX_INTEGER_BYTES) {
                            throw new StrictJsonException("Integer token exceeds " + MAX_INTEGER_BYTES + " bytes");
                        }
                    }
                    case VALUE_NUMBER_FLOAT ->
                        throw new StrictJsonException(
                                "Non-integral JSON number token is not permitted: " + parser.getString());
                    case VALUE_TRUE, VALUE_FALSE -> {}
                    default -> throw new StrictJsonException("Unsupported JSON token: " + token);
                }
                completedRoot = depth == 0;
            }
            if (tokens == 0) {
                throw new StrictJsonException("JSON input is empty");
            }
            return new JsonBudget.LexicalMetrics(
                    utf8Bytes, maxObservedDepth, (int) tokens, maxObservedStringChars, maxObservedContainerEntries);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException("Malformed JSON: " + ex.getMessage(), ex);
        }
    }

    static JsonMapper.Builder strictMapperBuilder() {
        var constraints = StreamReadConstraints.builder()
                .maxDocumentLength(FACTORY_MAX_DOC_BYTES)
                .maxNestingDepth(FACTORY_MAX_NESTING_DEPTH)
                .maxStringLength(FACTORY_MAX_STRING_CHARS)
                .maxNameLength(FACTORY_MAX_NAME_BYTES)
                .maxNumberLength(FACTORY_MAX_NUMBER_CHARS)
                .build();
        var jsonFactory = JsonFactory.builder()
                .streamReadConstraints(constraints)
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        return JsonMapper.builder(jsonFactory)
                .enable(
                        DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                        DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .changeDefaultNullHandling(_ -> JsonSetter.Value.forContentNulls(Nulls.FAIL))
                .changeDefaultPropertyInclusion(
                        _ -> JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.NON_NULL))
                .withCoercionConfig(LogicalType.Textual, cfg -> {
                    cfg.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Array, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Object, CoercionAction.Fail);
                })
                .withCoercionConfig(LogicalType.Boolean, cfg -> {
                    cfg.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.String, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Array, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Object, CoercionAction.Fail);
                })
                .withCoercionConfig(LogicalType.Integer, cfg -> {
                    cfg.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.String, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Array, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Object, CoercionAction.Fail);
                })
                .withCoercionConfig(LogicalType.Enum, cfg -> {
                    cfg.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Array, CoercionAction.Fail);
                    cfg.setCoercion(CoercionInputShape.Object, CoercionAction.Fail);
                })
                .withCoercionConfig(
                        LogicalType.POJO, cfg -> cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .withCoercionConfig(
                        LogicalType.Collection,
                        cfg -> cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .withCoercionConfig(
                        LogicalType.Map, cfg -> cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .withCoercionConfig(
                        LogicalType.Array, cfg -> cfg.setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .addModule(createStrictScalarModule());
    }

    private static SimpleModule createStrictScalarModule() {
        var intDeserialiser = new ExactIntDeserialiser();
        var longDeserialiser = new ExactLongDeserialiser();
        var module = new SimpleModule("OpenReunionStrictScalars");
        module.addDeserializer(Integer.class, intDeserialiser);
        module.addDeserializer(int.class, intDeserialiser);
        module.addDeserializer(Long.class, longDeserialiser);
        module.addDeserializer(long.class, longDeserialiser);
        return module;
    }

    private static final class ExactIntDeserialiser extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Integer) context.handleUnexpectedToken(Integer.class, parser);
            }
            String raw = parser.getString();
            if (!isCanonicalIntegerLexeme(raw)) {
                throw new StrictJsonException("Non-canonical 32-bit integer token: '" + raw + "'");
            }
            return parser.getIntValue();
        }
    }

    private static final class ExactLongDeserialiser extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Long) context.handleUnexpectedToken(Long.class, parser);
            }
            String raw = parser.getString();
            if (!isCanonicalIntegerLexeme(raw)) {
                throw new StrictJsonException("Non-canonical 64-bit integer token: '" + raw + "'");
            }
            return parser.getLongValue();
        }
    }
}
