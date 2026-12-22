package dev.blockagentspaces.bridge;

import java.util.*;

/** Small dependency-free parser for bridge request payloads: strings, integers, booleans, and shallow lists and objects of them. */
final class Json {
    private Json() { }
    static Map<String, Object> object(String body) {
        return new Parser(body).object();
    }
    static String requiredString(Map<String, Object> object, String key, int maxLength) {
        if (!object.containsKey(key)) throw new IllegalArgumentException(key + " is required");
        return string(object, key, maxLength, false);
    }
    static String optionalString(Map<String, Object> object, String key, int maxLength) {
        return object.containsKey(key) ? string(object, key, maxLength, true) : "";
    }
    static List<String> optionalStrings(Map<String, Object> object, String key, int maxItems, int maxItemLength) {
        if (!object.containsKey(key)) return List.of();
        Object raw = object.get(key);
        if (!(raw instanceof List<?> values)) throw new IllegalArgumentException(key + " must be an array of strings");
        if (values.size() > maxItems) throw new IllegalArgumentException(key + " has too many entries");
        List<String> result = new ArrayList<>();
        for (Object value : values) {
            if (!(value instanceof String text)) throw new IllegalArgumentException(key + " must be an array of strings");
            result.add(validateText(text, key, maxItemLength, false));
        }
        return List.copyOf(result);
    }
    /** A flat object of text values, such as a graph node's attributes or a runner's checks. */
    static Map<String, String> optionalStringMap(Map<String, Object> object, String key, int maxEntries, int maxValueLength) {
        if (!object.containsKey(key)) return Map.of();
        if (!(object.get(key) instanceof Map<?, ?> raw)) throw new IllegalArgumentException(key + " must be an object of strings");
        if (raw.size() > maxEntries) throw new IllegalArgumentException(key + " has too many entries");
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getValue() instanceof String text)) throw new IllegalArgumentException(key + " must be an object of strings");
            result.put(validateText((String) entry.getKey(), key, 64, false), validateText(text, key, maxValueLength, true));
        }
        return result;
    }
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> optionalObjects(Map<String, Object> object, String key, int maxItems) {
        if (!object.containsKey(key)) return List.of();
        if (!(object.get(key) instanceof List<?> values)) throw new IllegalArgumentException(key + " must be an array of objects");
        if (values.size() > maxItems) throw new IllegalArgumentException(key + " has too many entries");
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object value : values) {
            if (!(value instanceof Map<?, ?> item)) throw new IllegalArgumentException(key + " must be an array of objects");
            result.add((Map<String, Object>) item);
        }
        return result;
    }
    static boolean optionalBoolean(Map<String, Object> object, String key) {
        Object value = object.get(key);
        if (value == null) return false;
        if (!(value instanceof Boolean flag)) throw new IllegalArgumentException(key + " must be true or false");
        return flag;
    }
    static long requiredLong(Map<String, Object> object, String key) {
        Object value = object.get(key);
        if (!(value instanceof Long number)) throw new IllegalArgumentException(key + " must be an integer");
        return number;
    }
    static String quote(String value) { return "\"" + escape(value) + "\""; }
    static String escape(String value) { return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t"); }

    private static String string(Map<String, Object> object, String key, int maxLength, boolean allowBlank) {
        Object value = object.get(key);
        if (!(value instanceof String text)) throw new IllegalArgumentException(key + " must be a string");
        return validateText(text, key, maxLength, allowBlank);
    }
    private static String validateText(String text, String key, int maxLength, boolean allowBlank) {
        if (text.length() > maxLength) throw new IllegalArgumentException(key + " exceeds " + maxLength + " characters");
        if (!allowBlank && text.isBlank()) throw new IllegalArgumentException(key + " is required");
        if (text.chars().anyMatch(character -> character == 0 || (Character.isISOControl(character) && character != '\n' && character != '\t'))) {
            throw new IllegalArgumentException(key + " contains unsupported control characters");
        }
        return text;
    }

    private static final class Parser {
        private static final int MAX_DEPTH = 4;
        private final String source;
        private int cursor;
        private int depth;
        Parser(String source) {
            if (source == null || source.isBlank()) throw new IllegalArgumentException("request body must be a JSON object");
            this.source = source;
        }
        Map<String, Object> object() {
            whitespace();
            Map<String, Object> result = nested();
            end();
            return result;
        }
        private Map<String, Object> nested() {
            expect('{');
            if (++depth > MAX_DEPTH) throw new IllegalArgumentException("JSON is nested too deeply");
            Map<String, Object> result = new LinkedHashMap<>();
            whitespace();
            if (take('}')) { depth--; return result; }
            while (true) {
                whitespace(); String key = string(); whitespace(); expect(':'); whitespace();
                Object value = value();
                if (result.containsKey(key)) throw new IllegalArgumentException("duplicate key: " + key);
                // An explicit null means the same as leaving the field out.
                if (value != null) result.put(key, value);
                whitespace();
                if (take('}')) { depth--; return result; }
                expect(',');
            }
        }
        private Object value() {
            if (peek('"')) return string();
            if (peek('[')) return array();
            if (peek('{')) return nested();
            if (source.startsWith("true", cursor)) { cursor += 4; return Boolean.TRUE; }
            if (source.startsWith("false", cursor)) { cursor += 5; return Boolean.FALSE; }
            if (source.startsWith("null", cursor)) { cursor += 4; return null; }
            if (cursor < source.length() && (source.charAt(cursor) == '-' || Character.isDigit(source.charAt(cursor)))) return number();
            throw new IllegalArgumentException("unsupported JSON value");
        }
        private List<Object> array() {
            expect('[');
            if (++depth > MAX_DEPTH) throw new IllegalArgumentException("JSON is nested too deeply");
            whitespace(); List<Object> result = new ArrayList<>();
            if (take(']')) { depth--; return result; }
            while (true) {
                whitespace(); result.add(value()); whitespace();
                if (take(']')) { depth--; return result; }
                expect(',');
            }
        }
        private Long number() {
            int start = cursor;
            if (take('-') && (cursor == source.length() || !Character.isDigit(source.charAt(cursor)))) throw new IllegalArgumentException("invalid integer");
            while (cursor < source.length() && Character.isDigit(source.charAt(cursor))) cursor++;
            try { return Long.parseLong(source.substring(start, cursor)); }
            catch (NumberFormatException invalid) { throw new IllegalArgumentException("integer is out of range"); }
        }
        private String string() {
            expect('"'); StringBuilder result = new StringBuilder();
            while (cursor < source.length()) {
                char current = source.charAt(cursor++);
                if (current == '"') return result.toString();
                if (current < 0x20) throw new IllegalArgumentException("unescaped control character in string");
                if (current != '\\') { result.append(current); continue; }
                if (cursor == source.length()) throw new IllegalArgumentException("unterminated escape sequence");
                char escaped = source.charAt(cursor++);
                switch (escaped) {
                    case '"', '\\', '/' -> result.append(escaped);
                    case 'b' -> result.append('\b'); case 'f' -> result.append('\f'); case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r'); case 't' -> result.append('\t');
                    case 'u' -> result.append(unicode());
                    default -> throw new IllegalArgumentException("invalid escape sequence");
                }
            }
            throw new IllegalArgumentException("unterminated string");
        }
        private char unicode() {
            if (cursor + 4 > source.length()) throw new IllegalArgumentException("invalid unicode escape");
            String hex = source.substring(cursor, cursor + 4); cursor += 4;
            try { return (char) Integer.parseInt(hex, 16); }
            catch (NumberFormatException invalid) { throw new IllegalArgumentException("invalid unicode escape"); }
        }
        private void end() { whitespace(); if (cursor != source.length()) throw new IllegalArgumentException("unexpected trailing data"); }
        private void whitespace() { while (cursor < source.length() && Character.isWhitespace(source.charAt(cursor))) cursor++; }
        private void expect(char expected) { if (!take(expected)) throw new IllegalArgumentException("malformed JSON"); }
        private boolean take(char expected) { if (cursor < source.length() && source.charAt(cursor) == expected) { cursor++; return true; } return false; }
        private boolean peek(char expected) { return cursor < source.length() && source.charAt(cursor) == expected; }
    }
}
