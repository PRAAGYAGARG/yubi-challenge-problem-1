package com.yubi.bondengine.domain.trace;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Depth-first structural diff over canonical {@link JsonValue} trees (Section 7.6).
 */
public final class JsonDiff {

    private JsonDiff() {
    }

    public static String firstDiffPath(JsonValue expected, JsonValue actual) {
        return diff("$", expected, actual);
    }

    private static String diff(String path, JsonValue left, JsonValue right) {
        if (Objects.equals(left, right)) {
            return null;
        }
        if (left == null || right == null || !left.getClass().equals(right.getClass())) {
            return path;
        }
        if (left instanceof JsonValue.JsonObject lo && right instanceof JsonValue.JsonObject ro) {
            Map<String, JsonValue> lm = lo.fields();
            Map<String, JsonValue> rm = ro.fields();
            for (Map.Entry<String, JsonValue> entry : lm.entrySet()) {
                String key = entry.getKey();
                if (!rm.containsKey(key)) {
                    return path + "." + key;
                }
                String sub = diff(path + "." + key, entry.getValue(), rm.get(key));
                if (sub != null) {
                    return sub;
                }
            }
            for (String key : rm.keySet()) {
                if (!lm.containsKey(key)) {
                    return path + "." + key;
                }
            }
            return null;
        }
        if (left instanceof JsonValue.JsonArray la && right instanceof JsonValue.JsonArray ra) {
            List<JsonValue> le = la.elements();
            List<JsonValue> re = ra.elements();
            int min = Math.min(le.size(), re.size());
            for (int i = 0; i < min; i++) {
                String sub = diff(path + "[" + i + "]", le.get(i), re.get(i));
                if (sub != null) {
                    return sub;
                }
            }
            if (le.size() != re.size()) {
                return path + "[" + min + "]";
            }
            return null;
        }
        return path;
    }
}
