package org.openreunion.io.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Opaque parsed JSON object exposing Jackson-free envelope inspection, budget refinement, canonical checksum
 * computation, and typed DTO binding.
 */
public final class ParsedJsonObject {
    private final ObjectNode root;
    private final JsonBudget.LexicalMetrics metrics;

    ParsedJsonObject(ObjectNode root, JsonBudget.LexicalMetrics metrics) {
        this.root = Objects.requireNonNull(root, "root");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
    }

    /** Re-validates the already parsed lexical metrics against a narrower schema {@code budget}. */
    public void enforceBudget(JsonBudget budget) {
        Objects.requireNonNull(budget, "budget");
        metrics.verifyAgainst(budget);
    }

    /** Rejects objects with missing or extra fields. */
    public void requireFields(Set<String> fields) {
        if (root.size() != fields.size() || !fields.stream().allMatch(root::has)) {
            throw new StrictJsonException("JSON object does not have the required fields");
        }
    }

    /** Returns the property names declared on this object in iteration order. */
    public Set<String> fieldNames() {
        var names = new LinkedHashSet<String>();
        root.propertyNames().forEach(names::add);
        return Collections.unmodifiableSet(names);
    }

    /** Returns {@code true} when property {@code field} is present on this object (including an explicit null). */
    public boolean has(String field) {
        Objects.requireNonNull(field, "field");
        return root.has(field);
    }

    /** Returns {@code true} when property {@code field} is present with a JSON {@code null} literal value. */
    public boolean isNull(String field) {
        JsonNode node = root.get(Objects.requireNonNull(field, "field"));
        return node != null && node.isNull();
    }

    /** Returns {@code true} when property {@code field} is present with a JSON string value. */
    public boolean isString(String field) {
        JsonNode node = root.get(Objects.requireNonNull(field, "field"));
        return node != null && node.isString();
    }

    /** Returns the required string value of {@code field}, throwing {@link StrictJsonException} if absent or wrong. */
    public String requireString(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (node == null || !node.isString()) {
            throw new StrictJsonException("Property '" + field + "' must be a JSON string");
        }
        return node.stringValue();
    }

    /** Returns {@code true} when property {@code field} is an integral number fitting in signed 64-bit {@code long}. */
    public boolean isLong(String field) {
        JsonNode node = root.get(Objects.requireNonNull(field, "field"));
        return node != null && node.isIntegralNumber() && node.canConvertToLong();
    }

    /** Returns the signed 64-bit integer value of {@code field}, throwing {@link StrictJsonException} otherwise. */
    public long requireLong(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new StrictJsonException("Property '" + field + "' must be a signed 64-bit integer");
        }
        return node.longValue();
    }

    /** Returns the signed 32-bit integer value of {@code field}, throwing {@link StrictJsonException} otherwise. */
    public int requireInt(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (node == null || !node.isIntegralNumber() || !node.canConvertToInt()) {
            throw new StrictJsonException("Property '" + field + "' must be a signed 32-bit integer");
        }
        return node.intValue();
    }

    /** Returns the boolean value of {@code field}, throwing {@link StrictJsonException} otherwise. */
    public boolean requireBoolean(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (node == null || !node.isBoolean()) {
            throw new StrictJsonException("Property '" + field + "' must be a JSON boolean");
        }
        return node.booleanValue();
    }

    /** Returns {@code true} when property {@code field} is present with a nested JSON object value. */
    public boolean isObject(String field) {
        JsonNode node = root.get(Objects.requireNonNull(field, "field"));
        return node instanceof ObjectNode;
    }

    /** Returns a nested object view for {@code field}, throwing {@link StrictJsonException} if absent or wrong. */
    public ParsedJsonObject requireObject(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (!(node instanceof ObjectNode child)) {
            throw new StrictJsonException("Property '" + field + "' must be a JSON object");
        }
        return new ParsedJsonObject(child, metrics);
    }

    /** Returns an immutable list of nested objects stored under JSON array property {@code field}. */
    public List<ParsedJsonObject> requireObjectList(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (!(node instanceof ArrayNode array)) {
            throw new StrictJsonException("Property '" + field + "' must be a JSON array");
        }
        var items = new ArrayList<ParsedJsonObject>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JsonNode element = array.get(i);
            if (!(element instanceof ObjectNode child)) {
                throw new StrictJsonException("Array '" + field + "' element " + i + " must be a JSON object");
            }
            items.add(new ParsedJsonObject(child, metrics));
        }
        return List.copyOf(items);
    }

    /** Returns an immutable list of JSON strings stored under array property {@code field}. */
    public List<String> requireStringList(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (!(node instanceof ArrayNode array)) {
            throw new StrictJsonException("Property '" + field + "' must be a JSON array");
        }
        var items = new ArrayList<String>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JsonNode element = array.get(i);
            if (element == null || !element.isString()) {
                throw new StrictJsonException("Array '" + field + "' element " + i + " must be a JSON string");
            }
            items.add(element.stringValue());
        }
        return List.copyOf(items);
    }

    /** Returns an immutable list of signed 32-bit integers stored under array property {@code field}. */
    public List<Integer> requireIntList(String field) {
        Objects.requireNonNull(field, "field");
        JsonNode node = root.get(field);
        if (!(node instanceof ArrayNode array)) {
            throw new StrictJsonException("Property '" + field + "' must be a JSON array");
        }
        var items = new ArrayList<Integer>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JsonNode element = array.get(i);
            if (element == null || !element.isIntegralNumber() || !element.canConvertToInt()) {
                throw new StrictJsonException(
                        "Array '" + field + "' element " + i + " must be a signed 32-bit integer");
            }
            items.add(element.intValue());
        }
        return List.copyOf(items);
    }

    /** Converts this JSON object into a typed DTO using the shared strict {@code JsonMapper}. */
    public <T> T bind(Class<T> type) {
        Objects.requireNonNull(type, "type");
        try {
            return StrictJson.internalMapper().treeToValue(root, type);
        } catch (StrictJsonException ex) {
            throw ex;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new StrictJsonException("Strict JSON conversion failed: " + ex.getMessage(), ex);
        }
    }

    /** Converts this JSON object into a typed DTO using the supplied {@link StrictJsonBinder}. */
    public <T> T bind(StrictJsonBinder binder, Class<T> type) {
        return Objects.requireNonNull(binder, "binder").bind(this, type);
    }

    ObjectNode rootNode() {
        return root;
    }

    /** Encodes this object to a canonical JSON string. */
    public String toCanonicalString() {
        return CanonicalJson.toCanonicalStringNode(root);
    }

    /** Computes the 64-character lowercase SHA-256 hex digest of this object's canonical UTF-8 encoding. */
    public String canonicalSha256() {
        return CanonicalJson.sha256HexNode(root);
    }

    /**
     * Computes the canonical SHA-256 hex digest excluding only top-level member {@code topLevelField}, without mutating
     * this object.
     */
    public String canonicalSha256Excluding(String topLevelField) {
        Objects.requireNonNull(topLevelField, "topLevelField");
        return CanonicalJson.sha256HexExcludingField(root, topLevelField);
    }
}
