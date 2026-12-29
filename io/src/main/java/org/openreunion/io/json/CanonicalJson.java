package org.openreunion.io.json;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Canonical UTF-8 JSON serialiser and SHA-256 digest helper conforming to the native canonical checksum contract.
 *
 * <p>Emits compact JSON with zero layout whitespace, object member names sorted lexicographically by unsigned UTF-8
 * bytes (shorter prefix first), preserved array order, exact base-10 integer tokens, lowercase six-character Unicode
 * hex escapes for {@code U+0000..U+001F}, and raw UTF-8 scalars with unpaired surrogates and non-integral numbers
 * rejected. Accepts plain Java DTOs and computes SHA-256 digests streaming directly into {@link MessageDigest}.
 */
public final class CanonicalJson {
    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] HEX_DIGITS = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TRUE_BYTES = "true".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] FALSE_BYTES = "false".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NULL_BYTES = "null".getBytes(StandardCharsets.US_ASCII);
    private static final int DIGEST_BUFFER_BYTES = 4096;

    private CanonicalJson() {}

    /** Serialises a plain Java value or DTO to canonical UTF-8 JSON bytes with no BOM or trailing newline. */
    public static byte[] toCanonicalUtf8(Object value) {
        return toCanonicalUtf8Node(StrictJson.valueToTree(value));
    }

    /**
     * Converts an object once, adds its SHA-256 as a new top-level field, and writes within the byte budget. The digest
     * covers the same converted object before the digest field is added.
     */
    public static byte[] toCanonicalUtf8WithSha256(Object value, String digestField, int maxBytes) {
        return toCanonicalUtf8WithSha256(StrictJson.internalMapper(), value, digestField, maxBytes);
    }

    static byte[] toCanonicalUtf8WithSha256(JsonMapper mapper, Object value, String digestField, int maxBytes) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(digestField, "digestField");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("Canonical JSON byte budget must be positive");
        }
        if (!(StrictJson.valueToTree(mapper, value) instanceof ObjectNode object) || object.has(digestField)) {
            throw new StrictJsonException("Canonical checksum requires an object with no existing digest field");
        }
        var digest = new DigestSink(maxBytes);
        writeNode(digest, object);
        var envelope = mapper.createObjectNode().setAll(object);
        envelope.put(digestField, digest.finishHex());
        return toCanonicalUtf8Node(envelope, maxBytes);
    }

    /** Computes the 64-character lowercase SHA-256 hex digest of {@code value}'s canonical UTF-8 bytes. */
    public static String sha256Hex(Object value) {
        return sha256HexNode(StrictJson.valueToTree(value));
    }

    /** Computes the 64-character lowercase SHA-256 hex digest of raw bytes. */
    public static String sha256Hex(byte[] utf8Bytes) {
        Objects.requireNonNull(utf8Bytes, "utf8Bytes");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(utf8Bytes);
            return HEX.formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 digest algorithm unavailable", ex);
        }
    }

    static byte[] toCanonicalUtf8Node(JsonNode node) {
        return toCanonicalUtf8Node(node, Integer.MAX_VALUE);
    }

    private static byte[] toCanonicalUtf8Node(JsonNode node, int maxBytes) {
        Objects.requireNonNull(node, "node");
        var out = new ByteArraySink(maxBytes);
        writeNode(out, node);
        return out.toByteArray();
    }

    static String toCanonicalStringNode(JsonNode node) {
        return new String(toCanonicalUtf8Node(node), StandardCharsets.UTF_8);
    }

    static String sha256HexNode(JsonNode node) {
        Objects.requireNonNull(node, "node");
        var sink = new DigestSink(Integer.MAX_VALUE);
        writeNode(sink, node);
        return sink.finishHex();
    }

    static String sha256HexExcludingField(ObjectNode envelope, String excludedField) {
        Objects.requireNonNull(envelope, "envelope");
        Objects.requireNonNull(excludedField, "excludedField");
        var sink = new DigestSink(Integer.MAX_VALUE);
        writeObject(sink, envelope, excludedField);
        return sink.finishHex();
    }

    private sealed interface ByteSink permits ByteArraySink, DigestSink {
        void writeByte(int b);

        void writeBytes(byte[] bytes);
    }

    private static final class ByteArraySink implements ByteSink {
        private byte[] buffer;
        private int count;
        private final int maxBytes;

        ByteArraySink(int maxBytes) {
            buffer = new byte[Math.min(maxBytes, 4096)];
            this.maxBytes = maxBytes;
        }

        @Override
        public void writeByte(int b) {
            reserve(1);
            buffer[count++] = (byte) b;
        }

        @Override
        public void writeBytes(byte[] bytes) {
            reserve(bytes.length);
            System.arraycopy(bytes, 0, buffer, count, bytes.length);
            count += bytes.length;
        }

        private void reserve(int length) {
            requireRoom(maxBytes - count, length);
            int needed = count + length;
            if (needed > buffer.length) {
                int grown = buffer.length + Math.min(buffer.length, maxBytes - buffer.length);
                buffer = Arrays.copyOf(buffer, Math.max(needed, grown));
            }
        }

        byte[] toByteArray() {
            return Arrays.copyOf(buffer, count);
        }
    }

    private static final class DigestSink implements ByteSink {
        private final MessageDigest digest;
        private final byte[] buffer = new byte[DIGEST_BUFFER_BYTES];
        private int remainingBytes;
        private int position;

        DigestSink(int maxBytes) {
            remainingBytes = maxBytes;
            try {
                this.digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException("SHA-256 digest algorithm unavailable", ex);
            }
        }

        @Override
        public void writeByte(int b) {
            requireRoom(remainingBytes, 1);
            remainingBytes--;
            if (position == buffer.length) {
                flush();
            }
            buffer[position++] = (byte) b;
        }

        @Override
        public void writeBytes(byte[] bytes) {
            requireRoom(remainingBytes, bytes.length);
            remainingBytes -= bytes.length;
            int offset = 0;
            int remaining = bytes.length;
            while (remaining > 0) {
                int space = buffer.length - position;
                if (space == 0) {
                    flush();
                    space = buffer.length;
                }
                int chunk = Math.min(space, remaining);
                System.arraycopy(bytes, offset, buffer, position, chunk);
                position += chunk;
                offset += chunk;
                remaining -= chunk;
            }
        }

        String finishHex() {
            flush();
            return HEX.formatHex(digest.digest());
        }

        private void flush() {
            if (position > 0) {
                digest.update(buffer, 0, position);
                position = 0;
            }
        }
    }

    private static void requireRoom(int remainingBytes, int count) {
        if (count > remainingBytes) {
            throw new StrictJsonException("Canonical JSON exceeds its byte budget");
        }
    }

    private static void writeNode(ByteSink out, JsonNode node) {
        if (node.isObject()) {
            writeObject(out, node, null);
            return;
        }
        if (node.isArray()) {
            writeArray(out, node);
            return;
        }
        if (node.isString()) {
            writeString(out, node.stringValue());
            return;
        }
        if (node.isIntegralNumber()) {
            out.writeBytes(node.bigIntegerValue().toString().getBytes(StandardCharsets.US_ASCII));
            return;
        }
        if (node.isBoolean()) {
            out.writeBytes(node.booleanValue() ? TRUE_BYTES : FALSE_BYTES);
            return;
        }
        if (node.isNull()) {
            out.writeBytes(NULL_BYTES);
            return;
        }
        throw new StrictJsonException("Unsupported JSON node type in canonical encoding: " + node.getNodeType());
    }

    private record EncodedEntry(String key, byte[] utf8Key, JsonNode value) {}

    private static void writeObject(ByteSink out, JsonNode obj, String excludedTopLevelField) {
        var props = obj.properties();
        var entries = new ArrayList<EncodedEntry>(props.size());
        for (var entry : props) {
            String key = entry.getKey();
            if (excludedTopLevelField != null && excludedTopLevelField.equals(key)) {
                continue;
            }
            StrictJson.validateNoUnpairedSurrogates(key);
            entries.add(new EncodedEntry(key, key.getBytes(StandardCharsets.UTF_8), entry.getValue()));
        }
        entries.sort((a, b) -> Arrays.compareUnsigned(a.utf8Key(), b.utf8Key()));

        out.writeByte('{');
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                out.writeByte(',');
            }
            var entry = entries.get(i);
            writeString(out, entry.key());
            out.writeByte(':');
            writeNode(out, entry.value());
        }
        out.writeByte('}');
    }

    private static void writeArray(ByteSink out, JsonNode array) {
        out.writeByte('[');
        int size = array.size();
        for (int i = 0; i < size; i++) {
            if (i > 0) {
                out.writeByte(',');
            }
            writeNode(out, array.get(i));
        }
        out.writeByte(']');
    }

    private static void writeString(ByteSink out, String value) {
        out.writeByte('"');
        int len = value.length();
        for (int i = 0; i < len; i++) {
            char c = value.charAt(i);
            if (c == '"') {
                out.writeByte('\\');
                out.writeByte('"');
            } else if (c == '\\') {
                out.writeByte('\\');
                out.writeByte('\\');
            } else if (c < 0x20) {
                out.writeByte('\\');
                out.writeByte('u');
                out.writeByte('0');
                out.writeByte('0');
                out.writeByte(HEX_DIGITS[(c >>> 4) & 0xF]);
                out.writeByte(HEX_DIGITS[c & 0xF]);
            } else if (Character.isHighSurrogate(c)) {
                if (i + 1 >= len || !Character.isLowSurrogate(value.charAt(i + 1))) {
                    throw new StrictJsonException("Unpaired high UTF-16 surrogate in JSON string");
                }
                int codePoint = Character.toCodePoint(c, value.charAt(++i));
                out.writeByte(0xF0 | (codePoint >>> 18));
                out.writeByte(0x80 | ((codePoint >>> 12) & 0x3F));
                out.writeByte(0x80 | ((codePoint >>> 6) & 0x3F));
                out.writeByte(0x80 | (codePoint & 0x3F));
            } else if (Character.isLowSurrogate(c)) {
                throw new StrictJsonException("Unpaired low UTF-16 surrogate in JSON string");
            } else if (c < 0x80) {
                out.writeByte(c);
            } else if (c < 0x800) {
                out.writeByte(0xC0 | (c >>> 6));
                out.writeByte(0x80 | (c & 0x3F));
            } else {
                out.writeByte(0xE0 | (c >>> 12));
                out.writeByte(0x80 | ((c >>> 6) & 0x3F));
                out.writeByte(0x80 | (c & 0x3F));
            }
        }
        out.writeByte('"');
    }
}
