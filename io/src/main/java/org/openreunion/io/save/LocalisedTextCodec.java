package org.openreunion.io.save;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJsonException;

/**
 * Closed-schema JSON codec for {@link LocalisedText} descriptors persisted inside Native Save v1
 * {@code session.messages[*].detail}.
 *
 * <p>Top-level {@code detail} and {@code sequence.items} elements are always {@code "kind"}-discriminated objects.
 * Inside {@code Entry.arguments} and {@code Plural.extraArguments}, {@link LocalisedText.Plain} encodes canonically as
 * a bare JSON string and {@code {"kind":"plain",...}} is rejected. Nesting of {@link LocalisedText} objects is capped
 * at {@value #MAX_WIRE_NESTING_DEPTH} (disallowing nested {@link LocalisedText.Sequence} at max depth) so every
 * admitted payload remains strictly within {@code JsonBudget.NATIVE_SAVE.maxDepth() == 11}.
 */
final class LocalisedTextCodec {
    static final int MAX_WIRE_NESTING_DEPTH = 2;

    private static final Set<String> NONE_FIELDS = Set.of("kind");
    private static final Set<String> PLAIN_FIELDS = Set.of("kind", "text");
    private static final Set<String> ENTRY_NO_ARGS_FIELDS = Set.of("kind", "key");
    private static final Set<String> ENTRY_WITH_ARGS_FIELDS = Set.of("kind", "key", "arguments");
    private static final Set<String> PLURAL_NO_ARGS_FIELDS = Set.of("kind", "singularKey", "pluralKey", "count");
    private static final Set<String> PLURAL_WITH_ARGS_FIELDS =
            Set.of("kind", "singularKey", "pluralKey", "count", "extraArguments");
    private static final Set<String> SEQUENCE_FIELDS = Set.of("kind", "items");

    private LocalisedTextCodec() {}

    static Map<String, Object> encode(LocalisedText text) {
        return encodeObject(text, 0);
    }

    static LocalisedText decode(ParsedJsonObject object) {
        return decodeObject(object, 0, true);
    }

    private static Map<String, Object> encodeObject(LocalisedText text, int depth) {
        if (depth > MAX_WIRE_NESTING_DEPTH) {
            throw new StrictJsonException("LocalisedText nesting depth exceeds limit " + MAX_WIRE_NESTING_DEPTH);
        }
        return switch (text) {
            case LocalisedText.None _ -> Map.of("kind", "none");
            case LocalisedText.Plain(String value) -> {
                var map = new LinkedHashMap<String, Object>();
                map.put("kind", "plain");
                map.put("text", value);
                yield map;
            }
            case LocalisedText.Entry(TextKey key, Map<String, LocalisedText> args) -> {
                var map = new LinkedHashMap<String, Object>();
                map.put("kind", "entry");
                map.put("key", key.id());
                if (!args.isEmpty()) {
                    map.put("arguments", encodeArgs(args, depth + 1));
                }
                yield map;
            }
            case LocalisedText.Plural(
                    TextKey singularKey,
                    TextKey pluralKey,
                    long count,
                    Map<String, LocalisedText> extraArgs) -> {
                var map = new LinkedHashMap<String, Object>();
                map.put("kind", "plural");
                map.put("singularKey", singularKey.id());
                map.put("pluralKey", pluralKey.id());
                map.put("count", count);
                if (!extraArgs.isEmpty()) {
                    map.put("extraArguments", encodeArgs(extraArgs, depth + 1));
                }
                yield map;
            }
            case LocalisedText.Sequence(List<LocalisedText> items) -> {
                if (depth >= MAX_WIRE_NESTING_DEPTH) {
                    throw new StrictJsonException(
                            "LocalisedText sequence exceeds nesting depth limit " + MAX_WIRE_NESTING_DEPTH);
                }
                var encodedItems = new ArrayList<Map<String, Object>>(items.size());
                for (LocalisedText item : items) {
                    encodedItems.add(encodeObject(item, depth + 1));
                }
                var map = new LinkedHashMap<String, Object>();
                map.put("kind", "sequence");
                map.put("items", encodedItems);
                yield map;
            }
        };
    }

    private static Map<String, Object> encodeArgs(Map<String, LocalisedText> args, int nextDepth) {
        var encoded = new LinkedHashMap<String, Object>(args.size());
        for (var entry : args.entrySet()) {
            LocalisedText value = entry.getValue();
            if (value instanceof LocalisedText.Plain(String text)) {
                encoded.put(entry.getKey(), text);
            } else {
                encoded.put(entry.getKey(), encodeObject(value, nextDepth));
            }
        }
        return encoded;
    }

    private static LocalisedText decodeObject(ParsedJsonObject object, int depth, boolean allowPlainObject) {
        if (depth > MAX_WIRE_NESTING_DEPTH) {
            throw new StrictJsonException("LocalisedText nesting depth exceeds limit " + MAX_WIRE_NESTING_DEPTH);
        }
        String kind = object.requireString("kind");
        return switch (kind) {
            case "none" -> {
                object.requireFields(NONE_FIELDS);
                yield LocalisedText.NONE;
            }
            case "plain" -> {
                if (!allowPlainObject) {
                    throw new StrictJsonException(
                            "Plain LocalisedText arguments must encode as bare JSON strings, not objects");
                }
                object.requireFields(PLAIN_FIELDS);
                yield new LocalisedText.Plain(object.requireString("text"));
            }
            case "entry" -> decodeEntry(object, depth);
            case "plural" -> decodePlural(object, depth);
            case "sequence" -> decodeSequence(object, depth);
            default -> throw new StrictJsonException("Unsupported LocalisedText kind: " + kind);
        };
    }

    private static LocalisedText decodeEntry(ParsedJsonObject object, int depth) {
        boolean hasArgs = object.has("arguments");
        object.requireFields(hasArgs ? ENTRY_WITH_ARGS_FIELDS : ENTRY_NO_ARGS_FIELDS);
        TextKey key = parseTextKey(object.requireString("key"), "entry.key");
        Map<String, LocalisedText> args = hasArgs ? decodeArgs(object.requireObject("arguments"), depth + 1) : Map.of();
        if (hasArgs && args.isEmpty()) {
            throw new StrictJsonException("Empty 'arguments' object must be omitted for key: " + key.id());
        }
        try {
            return new LocalisedText.Entry(key, args);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid LocalisedText entry: " + ex.getMessage(), ex);
        }
    }

    private static LocalisedText decodePlural(ParsedJsonObject object, int depth) {
        boolean hasArgs = object.has("extraArguments");
        object.requireFields(hasArgs ? PLURAL_WITH_ARGS_FIELDS : PLURAL_NO_ARGS_FIELDS);
        TextKey singularKey = parseTextKey(object.requireString("singularKey"), "plural.singularKey");
        TextKey pluralKey = parseTextKey(object.requireString("pluralKey"), "plural.pluralKey");
        long count = object.requireLong("count");
        Map<String, LocalisedText> extraArgs =
                hasArgs ? decodeArgs(object.requireObject("extraArguments"), depth + 1) : Map.of();
        if (hasArgs && extraArgs.isEmpty()) {
            throw new StrictJsonException("Empty 'extraArguments' object must be omitted for plural");
        }
        try {
            return new LocalisedText.Plural(singularKey, pluralKey, count, extraArgs);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid LocalisedText plural: " + ex.getMessage(), ex);
        }
    }

    private static LocalisedText decodeSequence(ParsedJsonObject object, int depth) {
        if (depth >= MAX_WIRE_NESTING_DEPTH) {
            throw new StrictJsonException(
                    "LocalisedText sequence exceeds nesting depth limit " + MAX_WIRE_NESTING_DEPTH);
        }
        object.requireFields(SEQUENCE_FIELDS);
        List<ParsedJsonObject> rawItems = object.requireObjectList("items");
        var items = new ArrayList<LocalisedText>(rawItems.size());
        for (ParsedJsonObject rawItem : rawItems) {
            items.add(decodeObject(rawItem, depth + 1, true));
        }
        return new LocalisedText.Sequence(items);
    }

    private static Map<String, LocalisedText> decodeArgs(ParsedJsonObject argsObj, int nextDepth) {
        var decoded = new TreeMap<String, LocalisedText>();
        for (String name : argsObj.fieldNames()) {
            if (argsObj.isString(name)) {
                decoded.put(name, new LocalisedText.Plain(argsObj.requireString(name)));
            } else if (argsObj.isObject(name)) {
                decoded.put(name, decodeObject(argsObj.requireObject(name), nextDepth, false));
            } else {
                throw new StrictJsonException("LocalisedText argument '" + name + "' must be a JSON string or object");
            }
        }
        return decoded;
    }

    private static TextKey parseTextKey(String id, String field) {
        return TextKey.fromId(id).orElseThrow(() -> new StrictJsonException("Unknown TextKey in " + field + ": " + id));
    }
}
