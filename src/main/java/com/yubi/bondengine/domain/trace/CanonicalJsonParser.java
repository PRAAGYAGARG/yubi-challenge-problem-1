package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Pure domain JSON parser rejecting duplicate keys, NaN/Infinity, and excessive nesting (Section 7.2, 15.4).
 */
public final class CanonicalJsonParser {

    private static final int MAX_DEPTH = 64;

    private final String input;
    private int pos;

    private CanonicalJsonParser(String input) {
        this.input = input;
    }

    public static JsonValue parse(String json) {
        if (json == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "JSON input must not be null");
        }
        CanonicalJsonParser parser = new CanonicalJsonParser(json);
        parser.skipWhitespace();
        JsonValue root = parser.readValue(0);
        parser.skipWhitespace();
        if (parser.pos != parser.input.length()) {
            throw error("Unexpected trailing content at position " + parser.pos);
        }
        return root;
    }

    private JsonValue readValue(int depth) {
        if (depth > MAX_DEPTH) {
            throw error("JSON nesting depth exceeds " + MAX_DEPTH);
        }
        skipWhitespace();
        if (pos >= input.length()) {
            throw error("Unexpected end of JSON");
        }
        char c = input.charAt(pos);
        return switch (c) {
            case '{' -> readObject(depth + 1);
            case '[' -> readArray(depth + 1);
            case '"' -> new JsonValue.JsonString(readString());
            case 't' -> readLiteral("true", new JsonValue.JsonBoolean(true));
            case 'f' -> readLiteral("false", new JsonValue.JsonBoolean(false));
            case 'n' -> readLiteral("null", JsonValue.JsonNull.INSTANCE);
            default -> {
                if (c == '-' || (c >= '0' && c <= '9')) {
                    yield readNumber();
                }
                throw error("Unexpected character '" + c + "' at position " + pos);
            }
        };
    }

    private JsonValue.JsonObject readObject(int depth) {
        pos++; // '{'
        skipWhitespace();
        NavigableMap<String, JsonValue> map = new TreeMap<>(String::compareTo);
        if (peek('}')) {
            pos++;
            return new JsonValue.JsonObject(map);
        }
        while (true) {
            skipWhitespace();
            if (!peek('"')) {
                throw error("Expected object key string at position " + pos);
            }
            String key = readString();
            if (map.containsKey(key)) {
                throw error("Duplicate JSON key: " + key);
            }
            skipWhitespace();
            expect(':');
            JsonValue val = readValue(depth);
            if (val != JsonValue.JsonNull.INSTANCE) {
                map.put(key, val);
            }
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return new JsonValue.JsonObject(map);
            }
            expect(',');
        }
    }

    private JsonValue.JsonArray readArray(int depth) {
        pos++; // '['
        skipWhitespace();
        List<JsonValue> list = new ArrayList<>();
        if (peek(']')) {
            pos++;
            return new JsonValue.JsonArray(list);
        }
        while (true) {
            list.add(readValue(depth));
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return new JsonValue.JsonArray(list);
            }
            expect(',');
        }
    }

    private String readString() {
        expect('"');
        StringBuilder sb = new StringBuilder();
        while (pos < input.length()) {
            char c = input.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c < 0x20) {
                throw error("Unescaped control char in string at position " + (pos - 1));
            }
            if (c == '\\') {
                if (pos >= input.length()) {
                    throw error("Unterminated escape sequence");
                }
                char esc = input.charAt(pos++);
                switch (esc) {
                    case '"', '\\', '/' -> sb.append(esc);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> sb.append(readUnicodeEscape());
                    default -> throw error("Invalid escape \\" + esc);
                }
            } else {
                sb.append(c);
            }
        }
        throw error("Unterminated string literal");
    }

    private char readUnicodeEscape() {
        if (pos + 4 > input.length()) {
            throw error("Incomplete unicode escape");
        }
        int code = 0;
        for (int i = 0; i < 4; i++) {
            int digit = Character.digit(input.charAt(pos++), 16);
            if (digit < 0) {
                throw error("Invalid hex digit in unicode escape");
            }
            code = (code << 4) | digit;
        }
        return (char) code;
    }

    private JsonValue readNumber() {
        int start = pos;
        if (peek('-')) {
            pos++;
        }
        if (pos >= input.length() || !isDigit(input.charAt(pos))) {
            throw error("Invalid number at position " + start);
        }
        if (input.charAt(pos) == '0') {
            pos++;
            if (pos < input.length() && isDigit(input.charAt(pos))) {
                throw error("Leading zero in number at position " + start);
            }
        } else {
            while (pos < input.length() && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        boolean isFractionOrExp = false;
        if (peek('.')) {
            isFractionOrExp = true;
            pos++;
            if (pos >= input.length() || !isDigit(input.charAt(pos))) {
                throw error("Invalid fraction in number at position " + start);
            }
            while (pos < input.length() && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        if (peek('e') || peek('E')) {
            isFractionOrExp = true;
            pos++;
            if (peek('+') || peek('-')) {
                pos++;
            }
            if (pos >= input.length() || !isDigit(input.charAt(pos))) {
                throw error("Invalid exponent in number at position " + start);
            }
            while (pos < input.length() && isDigit(input.charAt(pos))) {
                pos++;
            }
        }
        String raw = input.substring(start, pos);
        if (!isFractionOrExp) {
            try {
                return new JsonValue.JsonInteger(Long.parseLong(raw));
            } catch (NumberFormatException ignored) {
                // Fall through to exact BigDecimal string
            }
        }
        try {
            return JsonValue.ofDecimal(new BigDecimal(raw));
        } catch (NumberFormatException ex) {
            throw error("Invalid decimal number: " + raw);
        }
    }

    private JsonValue readLiteral(String literal, JsonValue value) {
        if (!input.startsWith(literal, pos)) {
            throw error("Unexpected token at position " + pos);
        }
        pos += literal.length();
        return value;
    }

    private void skipWhitespace() {
        while (pos < input.length()) {
            char c = input.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else {
                break;
            }
        }
    }

    private boolean peek(char expected) {
        return pos < input.length() && input.charAt(pos) == expected;
    }

    private void expect(char expected) {
        if (pos >= input.length() || input.charAt(pos) != expected) {
            throw error("Expected '" + expected + "' at position " + pos);
        }
        pos++;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static DomainException error(String msg) {
        return new DomainException(ErrorCode.VALIDATION_ERROR, msg);
    }
}
