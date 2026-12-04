package com.yubi.bondengine.domain.trace;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Pure domain JSON tree for canonical serialisation and structural diffing (Section 7.2, 13.4).
 */
public sealed interface JsonValue permits
        JsonValue.JsonObject,
        JsonValue.JsonArray,
        JsonValue.JsonString,
        JsonValue.JsonInteger,
        JsonValue.JsonBoolean,
        JsonValue.JsonNull {

    static JsonString ofString(String value) {
        return new JsonString(value);
    }

    static JsonString ofDecimal(BigDecimal value) {
        return new JsonString(normaliseDecimal(value));
    }

    static JsonInteger ofInteger(long value) {
        return new JsonInteger(value);
    }

    static JsonBoolean ofBoolean(boolean value) {
        return new JsonBoolean(value);
    }

    static ObjectBuilder objectBuilder() {
        return new ObjectBuilder();
    }

    static String normaliseDecimal(BigDecimal value) {
        Objects.requireNonNull(value, "decimal");
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    record JsonObject(NavigableMap<String, JsonValue> fields) implements JsonValue {
        public JsonObject {
            NavigableMap<String, JsonValue> sorted = new TreeMap<>(String::compareTo);
            if (fields != null) {
                sorted.putAll(fields);
            }
            fields = Collections.unmodifiableNavigableMap(sorted);
        }

        public JsonValue get(String key) {
            return fields.get(key);
        }
    }

    record JsonArray(List<JsonValue> elements) implements JsonValue {
        public JsonArray {
            elements = List.copyOf(elements);
        }
    }

    record JsonString(String value) implements JsonValue {
        public JsonString {
            Objects.requireNonNull(value, "value");
        }
    }

    record JsonInteger(long value) implements JsonValue {
    }

    record JsonBoolean(boolean value) implements JsonValue {
    }

    record JsonNull() implements JsonValue {
        public static final JsonNull INSTANCE = new JsonNull();
    }

    final class ObjectBuilder {
        private final NavigableMap<String, JsonValue> map = new TreeMap<>(String::compareTo);

        private ObjectBuilder() {
        }

        public ObjectBuilder put(String key, JsonValue value) {
            if (value != null && value != JsonNull.INSTANCE) {
                map.put(key, value);
            }
            return this;
        }

        public ObjectBuilder putString(String key, String value) {
            if (value != null) {
                map.put(key, new JsonString(value));
            }
            return this;
        }

        public ObjectBuilder putDecimal(String key, BigDecimal value) {
            if (value != null) {
                map.put(key, ofDecimal(value));
            }
            return this;
        }

        public ObjectBuilder putInt(String key, long value) {
            map.put(key, new JsonInteger(value));
            return this;
        }

        public ObjectBuilder putBool(String key, boolean value) {
            map.put(key, new JsonBoolean(value));
            return this;
        }

        public JsonObject build() {
            return new JsonObject(map);
        }

        public Map<String, JsonValue> rawMap() {
            return map;
        }
    }
}
