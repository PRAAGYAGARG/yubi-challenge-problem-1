package com.yubi.bondengine.domain.trace;

import java.util.Iterator;
import java.util.Map;

/**
 * Deterministic canonical JSON writer conforming to Section 7.2.
 * No whitespace; keys sorted by UTF-16 code units; decimals emitted as normalised strings.
 */
public final class CanonicalJson {

    private CanonicalJson() {
    }

    public static String write(JsonValue value) {
        StringBuilder sb = new StringBuilder(256);
        append(sb, value);
        return sb.toString();
    }

    private static void append(StringBuilder sb, JsonValue value) {
        switch (value) {
            case JsonValue.JsonObject obj -> {
                sb.append('{');
                Iterator<Map.Entry<String, JsonValue>> it = obj.fields().entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry<String, JsonValue> entry = it.next();
                    appendString(sb, entry.getKey());
                    sb.append(':');
                    append(sb, entry.getValue());
                    if (it.hasNext()) {
                        sb.append(',');
                    }
                }
                sb.append('}');
            }
            case JsonValue.JsonArray arr -> {
                sb.append('[');
                for (int i = 0; i < arr.elements().size(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    append(sb, arr.elements().get(i));
                }
                sb.append(']');
            }
            case JsonValue.JsonString str -> appendString(sb, str.value());
            case JsonValue.JsonInteger num -> sb.append(num.value());
            case JsonValue.JsonBoolean bool -> sb.append(bool.value());
            case JsonValue.JsonNull ignored -> sb.append("null");
        }
    }

    private static void appendString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        sb.append("\\u00");
                        sb.append(Character.forDigit((c >> 4) & 0xF, 16));
                        sb.append(Character.forDigit(c & 0xF, 16));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }
}
