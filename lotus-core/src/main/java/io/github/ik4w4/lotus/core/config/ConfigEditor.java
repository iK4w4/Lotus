package io.github.ik4w4.lotus.core.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Line-based YAML scalar editor for /lotus config get/set. Edits one
 * scalar value in place so comments, ordering and list sections in the
 * live config.yml survive (YamlConfiguration.save would drop every
 * comment). Missing paths are inserted under their deepest existing
 * parent section, which is how old live files gain new keys.
 * Pure text in/out: unit-tested without a server.
 */
public final class ConfigEditor {
    private ConfigEditor() {}

    private static final Pattern KEY_LINE =
            Pattern.compile("^(\\s*)([A-Za-z0-9_][A-Za-z0-9_.-]*):(.*)$");
    private static final Pattern PATH_OK =
            Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]*");

    public static boolean validPath(String path) {
        if (path == null || !PATH_OK.matcher(path).matches()
                || path.contains("..") || path.endsWith(".")) {
            return false;
        }
        // A segment starting with '-' ("a.-b", "-x") can never be a
        // mapping key the line editor may insert: written under a
        // section it parses back as a list entry, not a key. Internal
        // hyphens (super-easy, max-balance) stay valid.
        for (String segment : path.split("\\.")) {
            if (segment.isEmpty() || segment.startsWith("-")) {
                return false;
            }
        }
        return true;
    }

    private static final class Node {
        int line; int indent; String key; String rawValue; String fullPath;
    }

    private static List<Node> nodes(List<String> lines) {
        List<Node> out = new ArrayList<Node>();
        List<String> stackKeys = new ArrayList<String>();
        List<Integer> stackIndents = new ArrayList<Integer>();
        // Indents of open block sequences ("- name: x" list-of-maps),
        // outermost first, plus the key indent of an open block
        // scalar body (-1 = none). Lines belonging to either are
        // values, not mapping keys: without this, the indented keys
        // of a list item surface as bogus paths (items.price) that
        // get/set/tab-complete would happily edit.
        List<Integer> listIndents = new ArrayList<Integer>();
        int blockScalarIndent = -1;
        int flowDepth = 0;
        char openQuote = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int indent = line.length()
                    - line.replaceFirst("^\\s+", "").length();
            if (blockScalarIndent >= 0) {
                if (indent > blockScalarIndent) continue;
                blockScalarIndent = -1;
            }
            if (openQuote != 0) {
                // Multiline quoted scalar body is text, not keys.
                if (closesQuote(line, openQuote)) openQuote = 0;
                continue;
            }
            if (flowDepth > 0) {
                // Multiline flow map/list body is a value, not keys.
                flowDepth += bracketDelta(line);
                if (flowDepth < 0) flowDepth = 0;
                continue;
            }
            boolean dash = trimmed.equals("-") || trimmed.startsWith("- ");
            if (dash) {
                while (!listIndents.isEmpty()
                        && listIndents.get(listIndents.size() - 1)
                                .intValue() > indent) {
                    listIndents.remove(listIndents.size() - 1);
                }
                if (listIndents.isEmpty()
                        || listIndents.get(listIndents.size() - 1)
                                .intValue() < indent) {
                    listIndents.add(Integer.valueOf(indent));
                }
                continue;
            }
            while (!listIndents.isEmpty()
                    && indent <= listIndents.get(listIndents.size() - 1)
                            .intValue()) {
                listIndents.remove(listIndents.size() - 1);
            }
            if (!listIndents.isEmpty()) {
                continue;
            }
            Matcher m = KEY_LINE.matcher(line);
            if (!m.matches()) continue;
            indent = m.group(1).length();
            String key = m.group(2);
            while (!stackIndents.isEmpty()
                    && stackIndents.get(stackIndents.size() - 1)
                            .intValue() >= indent) {
                stackIndents.remove(stackIndents.size() - 1);
                stackKeys.remove(stackKeys.size() - 1);
            }
            StringBuilder full = new StringBuilder();
            for (String k : stackKeys) full.append(k).append('.');
            full.append(key);
            Node node = new Node();
            node.line = i; node.indent = indent; node.key = key;
            node.rawValue = m.group(3).trim();
            node.fullPath = full.toString();
            out.add(node);
            String value = stripComment(node.rawValue);
            if (value.isEmpty()) {
                // Only section headers (empty value) nest deeper keys.
                stackKeys.add(key);
                stackIndents.add(Integer.valueOf(indent));
            } else if (value.startsWith("|") || value.startsWith(">")) {
                // Block scalar: its indented body is text, not keys.
                blockScalarIndent = indent;
            } else if ((value.startsWith("\"") || value.startsWith("'"))
                    && quotedEnd(value) < 0) {
                openQuote = value.charAt(0);
            } else {
                flowDepth = Math.max(0, bracketDelta(value));
            }
        }
        return unshadowed(out);
    }

    /** Net {/[ minus }/] in a line, ignoring quoted spans/comments. */
    private static int bracketDelta(String line) {
        int delta = 0;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (quote == '"' && c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#' && i > 0 && line.charAt(i - 1) == ' ') {
                break;
            } else if (c == '{' || c == '[') {
                delta++;
            } else if (c == '}' || c == ']') {
                delta--;
            }
        }
        return delta;
    }

    private static boolean closesQuote(String line, char quote) {
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote == '"' && c == '\\') i++;
            else if (c == quote) return true;
        }
        return false;
    }

    /**
     * Drop nodes the YAML parser never sees: with a duplicated key
     * or section the parser keeps only the LAST block, so every
     * earlier node at/under that path is shadowed. Addressing one
     * (get/set/insert/tab-complete) would edit a dead line and the
     * reload would silently ignore it. A node is shadowed when a
     * later node repeats it or any of its ancestors.
     */
    private static List<Node> unshadowed(List<Node> all) {
        java.util.Map<String, Integer> lastAt =
                new java.util.HashMap<String, Integer>();
        for (int i = 0; i < all.size(); i++) {
            lastAt.put(all.get(i).fullPath, Integer.valueOf(i));
        }
        List<Node> out = new ArrayList<Node>();
        for (int i = 0; i < all.size(); i++) {
            Node node = all.get(i);
            boolean shadowed = false;
            String path = node.fullPath;
            int dot = path.length();
            while (dot > 0) {
                Integer last = lastAt.get(path.substring(0, dot));
                if (last != null && last.intValue() > i) {
                    shadowed = true;
                    break;
                }
                dot = path.lastIndexOf('.', dot - 1);
            }
            if (!shadowed) out.add(node);
        }
        return out;
    }

    static String stripComment(String raw) {
        if (raw == null) return "";
        String v = raw.trim();
        if (v.startsWith("#")) return "";
        if (v.startsWith("\"") || v.startsWith("'")) {
            int end = quotedEnd(v);
            return end >= 0 ? v.substring(0, end + 1) : v;
        }
        int hash = v.indexOf(" #");
        return (hash >= 0 ? v.substring(0, hash) : v).trim();
    }

    /** Index of the closing quote of a quoted scalar, or -1. */
    static int quotedEnd(String v) {
        char quote = v.charAt(0);
        for (int i = 1; i < v.length(); i++) {
            char c = v.charAt(i);
            if (quote == '"' && c == '\\') {
                i++;
            } else if (c == quote) {
                if (quote == '\'' && i + 1 < v.length()
                        && v.charAt(i + 1) == '\'') {
                    i++;
                } else {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Trailing " # comment" of a raw value, or "" when none. */
    static String trailingComment(String raw) {
        String v = raw.trim();
        int from = 0;
        if (v.startsWith("\"") || v.startsWith("'")) {
            int end = quotedEnd(v);
            if (end < 0) return "";
            from = end + 1;
        }
        int hash = v.indexOf(" #", from);
        return hash >= 0 ? " " + v.substring(hash + 1) : "";
    }

    /** Raw scalar at path (comment stripped), or null when absent/section. */
    public static String get(List<String> lines, String path) {
        // Duplicate keys: the YAML parser keeps the LAST one, so
        // get/set must address that line, not the first shadow.
        List<Node> all = nodes(lines);
        for (int i = all.size() - 1; i >= 0; i--) {
            Node node = all.get(i);
            if (node.fullPath.equals(path)) {
                String v = stripComment(node.rawValue);
                return v.isEmpty() ? null : v;
            }
        }
        return null;
    }

    public static boolean isSection(List<String> lines, String path) {
        List<Node> all = nodes(lines);
        for (int i = all.size() - 1; i >= 0; i--) {
            Node node = all.get(i);
            if (node.fullPath.equals(path)) {
                return stripComment(node.rawValue).isEmpty();
            }
        }
        return false;
    }

    /** Every scalar leaf path, for tab completion (no duplicates). */
    public static List<String> scalarPaths(List<String> lines) {
        List<String> out = new ArrayList<String>();
        for (Node node : nodes(lines)) {
            String v = stripComment(node.rawValue);
            if (!v.isEmpty() && !v.startsWith("[") && !v.startsWith("{")
                    && !out.contains(node.fullPath)) {
                out.add(node.fullPath);
            }
        }
        return out;
    }

    /**
     * Set path to rawYamlValue (already validated/formatted). Replaces
     * in place keeping indentation and trailing comment, or inserts
     * the missing tail under the deepest existing parent section.
     * Returns false only when path is a section header.
     */
    public static boolean set(List<String> lines, String path,
                              String rawYamlValue) {
        List<Node> all = nodes(lines);
        for (int i = all.size() - 1; i >= 0; i--) {
            Node node = all.get(i);
            if (node.fullPath.equals(path)) {
                if (stripComment(node.rawValue).isEmpty()) return false;
                String comment = trailingComment(node.rawValue);
                lines.set(node.line, spaces(node.indent) + node.key
                        + ": " + rawYamlValue + comment);
                return true;
            }
        }
        String[] parts = path.split("\\.");
        // An ancestor written inline ({...} or [...]) cannot gain a
        // nested key without duplicating it: refuse, edit file instead.
        for (int depth = 1; depth < parts.length; depth++) {
            String prefix = join(parts, depth);
            Node ancestor = null;
            for (Node node : all) {
                if (node.fullPath.equals(prefix)) ancestor = node;
            }
            if (ancestor != null
                    && !stripComment(ancestor.rawValue).isEmpty()) {
                return false;
            }
        }
        Node parent = null;
        int parentDepth = 0;
        for (int depth = parts.length - 1; depth >= 1; depth--) {
            String prefix = join(parts, depth);
            for (Node node : all) {
                // Last matching section wins: inserting under an
                // earlier duplicate section writes into a block the
                // YAML parser discards.
                if (node.fullPath.equals(prefix)
                        && stripComment(node.rawValue).isEmpty()) {
                    parent = node;
                    parentDepth = depth;
                }
            }
            if (parent != null) break;
        }
        if (parent != null) {
            // A section whose body is a list (items: then "- a")
            // cannot gain a nested key: inserting one after the
            // entries corrupts the YAML. The first body line decides
            // (a deeper list under a child key is fine).
            for (int i = parent.line + 1; i < lines.size(); i++) {
                String line = lines.get(i);
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int indent = line.length()
                        - line.replaceFirst("^\\s+", "").length();
                if (indent < parent.indent) break;
                if (trimmed.equals("-") || trimmed.startsWith("- ")) {
                    return false;
                }
                break;
            }
        }
        List<String> insert = new ArrayList<String>();
        int baseIndent = parent == null ? 0 : parent.indent + 2;
        for (int i = parentDepth; i < parts.length; i++) {
            int indent = baseIndent + (i - parentDepth) * 2;
            if (i == parts.length - 1) {
                insert.add(spaces(indent) + parts[i] + ": " + rawYamlValue);
            } else {
                insert.add(spaces(indent) + parts[i] + ":");
            }
        }
        int at = lines.size();
        if (parent != null) {
            at = parent.line + 1;
            while (at < lines.size()) {
                String line = lines.get(at);
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    int indent = line.length()
                            - line.replaceFirst("^\\s+", "").length();
                    if (indent <= parent.indent) break;
                }
                at++;
            }
        }
        lines.addAll(at, insert);
        return true;
    }

    private static String join(String[] parts, int count) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append('.');
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    private static String spaces(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(' ');
        return sb.toString();
    }

    /**
     * Validate admin input against the existing/bundled raw value type
     * (null existing = infer from input) plus known range rules.
     * Returns the YAML raw value to write, or null + reason in error[0].
     */
    public static String validate(String path, String input,
                                  String existingRaw, String[] error) {
        String value = input == null ? "" : input.trim();
        if (value.isEmpty()) {
            error[0] = "empty value";
            return null;
        }
        String type = typeOf(existingRaw);
        if (type == null) type = typeOf(value);
        if (type == null) type = "string";
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.equals("economy.provider")) {
            String normalized = value.toLowerCase(Locale.ROOT)
                    .replace('_', '-').replace(' ', '-');
            if (!normalized.equals("lotus")
                    && !normalized.equals("vault-external")) {
                error[0] = "must be lotus or vault-external";
                return null;
            }
            return normalized;
        }
        if ("boolean".equals(type)) {
            value = unquote(value);
            if (!value.equalsIgnoreCase("true")
                    && !value.equalsIgnoreCase("false")) {
                error[0] = "must be true or false";
                return null;
            }
            return value.toLowerCase(Locale.ROOT);
        }
        if ("integer".equals(type) || "double".equals(type)) {
            value = unquote(value);
            double num;
            try {
                num = Double.parseDouble(value);
            } catch (NumberFormatException bad) {
                error[0] = "must be a number";
                return null;
            }
            if (Double.isNaN(num) || Double.isInfinite(num)) {
                error[0] = "must be a finite number";
                return null;
            }
            String range = rangeError(lower, num);
            if (range != null) {
                error[0] = range;
                return null;
            }
            if ("integer".equals(type)) {
                if (num != Math.floor(num)) {
                    error[0] = "must be a whole number";
                    return null;
                }
                if (num < -9223372036854775808.0 || num >= 9223372036854775808.0) {
                    error[0] = "number too large";
                    return null;
                }
                return String.valueOf((long) num);
            }
            // Normalised form: "+.5" / "5." / "1e3" typed by an admin
            // must read back as the same double from YAML.
            return String.valueOf(num);
        }
        // string: quote when YAML would misread it as another type or
        // structure (number/bool/null, anchor, alias, tag, flow, block
        // scalar, comment, mapping colon, leading indicator).
        if (!needsQuote(value)) {
            return value;
        }
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') out.append("\\\\");
            else if (c == '"') out.append("\\\"");
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t");
            else if (c < 0x20 || c == 0x7f) {
                out.append(String.format("\\u%04x", (int) c));
            } else out.append(c);
        }
        return out.append('"').toString();
    }

    /** True when a plain YAML scalar would not read back as this string. */
    static boolean needsQuote(String value) {
        if (value.isEmpty()) return true;
        String v = value.trim();
        if (!v.equals(value)) return true;
        if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")
                || v.equalsIgnoreCase("null") || v.equals("~")
                || v.equalsIgnoreCase(".nan") || v.equalsIgnoreCase(".inf")
                || v.equalsIgnoreCase("-.inf")
                || v.equalsIgnoreCase("yes") || v.equalsIgnoreCase("no")
                || v.equalsIgnoreCase("on") || v.equalsIgnoreCase("off")) {
            return true;
        }
        if (v.matches("-?(\\d+|\\d*\\.\\d+|\\d+\\.\\d*)([eE][+-]?\\d+)?")) {
            return true; // would read back as a number, not a string
        }
        char first = v.charAt(0);
        if ("-?:,[]{}#&*!|>'\"%@`".indexOf(first) >= 0) return true;
        if (v.contains(": ") || v.contains(" #") || v.endsWith(":")) {
            return true;
        }
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c < 0x20 || c == 0x7f) return true;
        }
        return false;
    }

    private static String rangeError(String lowerPath, double num) {
        if (lowerPath.endsWith("max-balance") && num < 0) {
            return "max-balance must be >= 0 (0 = no cap)";
        }
        if (lowerPath.contains("sell.prices.") && num <= 0) {
            return "sell price must be > 0";
        }
        if (lowerPath.endsWith("fallback.multiplier")
                && (num < 0 || num > 10)) {
            return "multiplier must be 0..10";
        }
        if (lowerPath.endsWith("min-fraction") && (num < 0 || num > 1)) {
            return "min-fraction must be 0..1";
        }
        if (lowerPath.endsWith("max-amplifier") && (num < 0 || num > 10)) {
            return "max-amplifier must be 0..10";
        }
        if ((lowerPath.contains("percent") || lowerPath.endsWith("-chance"))
                && (num < 0 || num > 1000)) {
            return "percent must be 0..1000";
        }
        if ((lowerPath.contains("price") || lowerPath.contains("coins")
                || lowerPath.contains("cap")) && num < 0) {
            return "must be >= 0";
        }
        // Durations, sizes and counts are never negative in any Lotus
        // config (no bundled default is negative); coordinates such as
        // lobby.spawn.x do not match these words and stay free.
        String[] nonNegative = {"cooldown", "seconds", "ticks", "radius",
                "interval", "delay", "duration", "minutes", "hours",
                "days", "amount", "limit", "size", "depth", "max-", "min-",
                "-max", "-min", "count", "slots", "attempts", "weight"};
        for (String word : nonNegative) {
            if (lowerPath.contains(word) && num < 0) {
                return "must be >= 0";
            }
        }
        if (lowerPath.contains("ticks") && num > 72000) {
            return "ticks must be <= 72000 (1 hour)";
        }
        return null;
    }

    static String typeOf(String raw) {
        if (raw == null) return null;
        String v = stripComment(raw);
        if (v.isEmpty() || v.startsWith("[") || v.startsWith("{")) {
            return null;
        }
        // A quoted bool/number ("true", '5') is a string to YAML, but
        // every Lotus loader reads it as the bool/number it spells
        // (or warns and falls back). Type it as what it spells so
        // validate only accepts that type and writes it back
        // unquoted, repairing the value instead of letting an admin
        // store arbitrary text in a boolean key.
        v = unquote(v);
        if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) {
            return "boolean";
        }
        if (v.matches("[+-]?\\d+")) return "integer";
        if (v.matches("[+-]?(\\d+\\.\\d*|\\.\\d+|\\d+)"
                + "([eE][+-]?\\d+)?")) return "double";
        return "string";
    }

    /** Strip one layer of matching single/double quotes, if present. */
    public static String unquote(String raw) {
        if (raw == null) return null;
        String v = raw.trim();
        if (v.length() >= 2
                && ((v.startsWith("\"") && v.endsWith("\""))
                        || (v.startsWith("'") && v.endsWith("'")))) {
            String inner = v.substring(1, v.length() - 1);
            return v.startsWith("'")
                    ? inner.replace("''", "'")
                    : inner.replace("\\\"", "\"")
                            .replace("\\\\", "\\");
        }
        return v;
    }

    /**
     * Boolean a raw scalar spells, quoted or not, including the
     * YAML 1.1 forms SnakeYAML parses as booleans (yes/no/on/off).
     * Null when it spells no boolean.
     */
    public static Boolean boolValue(String raw) {
        if (raw == null) return null;
        String v = unquote(stripComment(raw)).toLowerCase(Locale.ROOT);
        if (v.equals("true") || v.equals("yes") || v.equals("on")) {
            return Boolean.TRUE;
        }
        if (v.equals("false") || v.equals("no") || v.equals("off")) {
            return Boolean.FALSE;
        }
        return null;
    }
}
