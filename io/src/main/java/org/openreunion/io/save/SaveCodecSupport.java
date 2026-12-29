package org.openreunion.io.save;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.OreAmounts;
import org.openreunion.stores.OreStock;
import org.openreunion.time.GameDate;

/** Shared validation helpers, value DTOs, and primitive codecs used across {@code org.openreunion.io.save}. */
final class SaveCodecSupport {
    private SaveCodecSupport() {}

    static <T> T required(T value, String field) {
        if (value == null) {
            throw new StrictJsonException("Missing " + field);
        }
        return value;
    }

    static void same(String field, Object actual, Object expected) {
        if (!Objects.equals(expected, actual)) {
            throw new StrictJsonException("Invalid " + field);
        }
    }

    static void requireInactive(String field, Object actual, Object expected) {
        if (!expected.equals(actual)) {
            throw new StrictJsonException("Missing or unsupported native state in " + field);
        }
    }

    static int requireStoryTimer(Integer raw, String field) {
        int value = required(raw, field);
        if (value < 0 || value > Short.MAX_VALUE) {
            throw new StrictJsonException(field + " out of range 0.." + Short.MAX_VALUE + ": " + value);
        }
        return value;
    }

    static BodyRef body(DefinitionCatalogue catalogue, BodyRef ref) {
        catalogue.bodyByRef(required(ref, "body key"));
        return ref;
    }

    static BodyRef body(DefinitionCatalogue catalogue, String key) {
        try {
            var ref = BodyRef.parseTaggedKey(required(key, "body key"));
            catalogue.bodyByRef(ref);
            return ref;
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid body key: " + key, ex);
        }
    }

    static GameDate parseDate(DateDto dto) {
        if (dto.year() == null || dto.month() == null || dto.day() == null || dto.hour() == null) {
            throw new StrictJsonException("Missing date fields");
        }
        try {
            return new GameDate(dto.year(), dto.month(), dto.day(), dto.hour());
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid campaign date", ex);
        }
    }

    static Map<String, Object> encodeDate(GameDate date) {
        var map = new LinkedHashMap<String, Object>();
        map.put("year", date.year());
        map.put("month", date.month());
        map.put("day", date.day());
        map.put("hour", date.hour());
        return map;
    }

    static OreAmounts parseHomeOres(HomeOresDto dto) {
        if (dto == null
                || dto.detoxin() == null
                || dto.energon() == null
                || dto.kremir() == null
                || dto.lepitium() == null
                || dto.raenium() == null
                || dto.texon() == null) {
            throw new StrictJsonException("Missing homeOres fields");
        }
        try {
            return new OreAmounts(
                    dto.detoxin(), dto.energon(), dto.kremir(), dto.lepitium(), dto.raenium(), dto.texon());
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid homeOres values", ex);
        }
    }

    static OreStock parseSignedOreStock(HomeOresDto dto) {
        if (dto == null
                || dto.detoxin() == null
                || dto.energon() == null
                || dto.kremir() == null
                || dto.lepitium() == null
                || dto.raenium() == null
                || dto.texon() == null) {
            throw new StrictJsonException("Missing signed ore stock fields");
        }
        return new OreStock(dto.detoxin(), dto.energon(), dto.kremir(), dto.lepitium(), dto.raenium(), dto.texon());
    }

    static Map<String, Object> encodeHomeOres(OreAmounts ores) {
        var map = new LinkedHashMap<String, Object>();
        map.put("detoxin", ores.detoxin());
        map.put("energon", ores.energon());
        map.put("kremir", ores.kremir());
        map.put("lepitium", ores.lepitium());
        map.put("raenium", ores.raenium());
        map.put("texon", ores.texon());
        return map;
    }

    static Map<String, Object> encodeOreStock(OreStock stock) {
        var map = new LinkedHashMap<String, Object>();
        map.put("detoxin", stock.detoxin());
        map.put("energon", stock.energon());
        map.put("kremir", stock.kremir());
        map.put("lepitium", stock.lepitium());
        map.put("raenium", stock.raenium());
        map.put("texon", stock.texon());
        return map;
    }

    record DateDto(Integer year, Integer month, Integer day, Integer hour) {}

    record HomeOresDto(
            Integer detoxin, Integer energon, Integer kremir, Integer lepitium, Integer raenium, Integer texon) {}
}
