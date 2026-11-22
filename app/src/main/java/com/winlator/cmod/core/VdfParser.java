package com.winlator.cmod.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Valve's KeyValues text format ({@code libraryfolders.vdf}, {@code appmanifest_*.acf},
 * {@code steam_client_win64} and every other manifest the Steam client ships).
 *
 * <p>Adapted from Bannerlator's {@code core/VdfParser.kt}, which is the parser used for the same
 * three files there. Written as a small hand parser on purpose: a full VDF library would be a new
 * dependency for reading six keys, and the format is regular - quoted keys, quoted or braced
 * values, optional {@code //} comments, and {@code \} escapes inside strings.
 *
 * <p>The tree keeps both kinds of entries: {@link Node#string(String)} returns a scalar child
 * ({@code "path" "Z:\\steam"}) and {@link Node#node(String)} a braced child, so a caller never has
 * to know which shape a particular file uses. Missing keys return {@code null} / {@code ""}
 * instead of throwing: an install manifest edited by hand must not crash the library scan.
 */
public final class VdfParser {

    private VdfParser() {}

    /** One braced block: ordered string values plus ordered child blocks. */
    public static final class Node {
        private final Map<String, String> values = new LinkedHashMap<>();
        private final Map<String, Node> children = new LinkedHashMap<>();

        public String string(String key) {
            String value = values.get(key);
            return value != null ? value : "";
        }

        public String string(String key, String fallback) {
            String value = values.get(key);
            return value != null && !value.isEmpty() ? value : fallback;
        }

        public long number(String key, long fallback) {
            try {
                return Long.parseLong(string(key).trim());
            }
            catch (NumberFormatException e) {
                return fallback;
            }
        }

        public Node node(String key) {
            return children.get(key);
        }

        public List<String> keys() {
            List<String> keys = new ArrayList<>(children.keySet());
            keys.addAll(values.keySet());
            return keys;
        }

        public Map<String, String> values() {
            return values;
        }

        public Map<String, Node> children() {
            return children;
        }
    }

    /** Parses a whole document; never returns null (an empty document yields an empty node). */
    public static Node parse(String text) {
        Parser parser = new Parser(text);
        Node root = new Node();
        parser.parseInto(root);
        return root;
    }

    private static final class Parser {
        private final String text;
        private int index;

        Parser(String text) {
            this.text = text != null ? text : "";
        }

        void parseInto(Node node) {
            while (true) {
                String key = nextToken();
                if (key == null) return;
                if ("}".equals(key)) return;
                String value = nextToken();
                if (value == null) return;
                if ("{".equals(value)) {
                    Node child = new Node();
                    parseInto(child);
                    node.children.put(key, child);
                }
                else if (!"}".equals(value)) {
                    node.values.put(key, value);
                }
            }
        }

        /** Next quoted string or brace, or null at end of input. */
        private String nextToken() {
            while (index < text.length()) {
                char c = text.charAt(index);
                if (Character.isWhitespace(c) || c == '\uFEFF') {
                    index++;
                    continue;
                }
                if (c == '/' && index + 1 < text.length() && text.charAt(index + 1) == '/') {
                    while (index < text.length() && text.charAt(index) != '\n') index++;
                    continue;
                }
                if (c == '{' || c == '}') {
                    index++;
                    return String.valueOf(c);
                }
                if (c == '"') return readQuoted();
                StringBuilder bare = new StringBuilder();
                while (index < text.length()) {
                    char b = text.charAt(index);
                    if (Character.isWhitespace(b) || b == '{' || b == '}') break;
                    bare.append(b);
                    index++;
                }
                if (bare.length() == 0) {
                    index++;
                    continue;
                }
                return bare.toString();
            }
            return null;
        }

        private String readQuoted() {
            index++;
            StringBuilder out = new StringBuilder();
            while (index < text.length()) {
                char c = text.charAt(index++);
                if (c == '\\' && index < text.length()) {
                    char escaped = text.charAt(index++);
                    switch (escaped) {
                        case 'n': out.append('\n'); break;
                        case 't': out.append('\t'); break;
                        case '\\': out.append('\\'); break;
                        case '"': out.append('"'); break;
                        default: out.append(escaped); break;
                    }
                    continue;
                }
                if (c == '"') break;
                out.append(c);
            }
            return out.toString();
        }
    }
}
