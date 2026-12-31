package io.github.ik4w4.lotus.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Comment-preserving config.yml writer for the lobby wizard. Bukkit's
 * saveConfig() rewrites the whole file and strips every comment, so
 * wizard edits (template, toggles, spawn/NPC positions, hologram
 * lines) are applied as targeted line edits instead: only the changed
 * key's line (or list block) is replaced, everything else - comments,
 * ordering, blank lines - is byte-identical. Missing keys/sections
 * (older config.yml) are created inside their parent section.
 * Pure string logic, unit-tested.
 */
public final class LobbyConfigWriter {
    private LobbyConfigWriter() { }

    /** YAML single-quoted string ('' escapes a quote). */
    public static String quote(String value) {
        // Single-line only: a raw newline/control char inside the
        // quoted scalar would break the YAML structure on reload.
        String clean = (value == null ? "" : value)
                .replaceAll("[\\r\\n\\t\\u0000-\\u001f\\u007f]", " ");
        return "'" + clean.replace("'", "''") + "'";
    }

    /** Set a scalar: path like {"lobby","template","size"}, raw YAML value. */
    public static String setScalar(String yaml, String[] path, String value) {
        List<String> lines = split(yaml);
        set(lines, path, Arrays.asList(value), false);
        return join(lines);
    }

    /** Set a string list (each entry single-quoted; empty -> []). */
    public static String setStringList(String yaml, String[] path,
                                       List<String> values) {
        List<String> lines = split(yaml);
        if (values == null || values.isEmpty()) {
            set(lines, path, Arrays.asList("[]"), false);
        } else {
            List<String> items = new ArrayList<String>();
            for (String v : values) items.add(quote(v));
            set(lines, path, items, true);
        }
        return join(lines);
    }

    private static List<String> split(String yaml) {
        String text = yaml == null ? "" : yaml.replace("\r\n", "\n");
        List<String> lines = new ArrayList<String>(
                Arrays.asList(text.split("\n", -1)));
        // Drop the phantom line after a trailing newline; join re-adds it.
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static String join(List<String> lines) {
        StringBuilder out = new StringBuilder();
        for (String line : lines) out.append(line).append('\n');
        return out.toString();
    }

    private static int indentOf(String line) {
        int i = 0;
        while (i < line.length() && line.charAt(i) == ' ') i++;
        return i;
    }

    private static boolean blankOrComment(String line) {
        String t = line.trim();
        return t.isEmpty() || t.startsWith("#");
    }

    /** Key name of a "key: ..." line at exactly this indent, else null. */
    private static String keyAt(String line, int indent) {
        if (blankOrComment(line) || indentOf(line) != indent) return null;
        String rest = line.substring(indent);
        int colon = rest.indexOf(':');
        if (colon <= 0) return null;
        String key = rest.substring(0, colon).trim();
        if (key.startsWith("-") || key.contains(" ") || key.contains("#")) {
            return null;
        }
        // "key:" or "key: value" only (not "key:value" prose).
        if (colon + 1 < rest.length() && rest.charAt(colon + 1) != ' ') {
            return null;
        }
        return key;
    }

    /** End (exclusive) of the section owned by the key line at idx. */
    private static int sectionEnd(List<String> lines, int idx, int indent) {
        for (int i = idx + 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (blankOrComment(line)) continue;
            if (indentOf(line) <= indent) return i;
        }
        return lines.size();
    }

    /** Indent of a section's child keys, or parent indent + 2. */
    private static int childIndent(List<String> lines, int idx, int indent,
                                   int end) {
        for (int i = idx + 1; i < end; i++) {
            String line = lines.get(i);
            if (blankOrComment(line)) continue;
            int child = indentOf(line);
            if (child > indent && !line.trim().startsWith("-")) return child;
            if (child > indent) return indent + 2; // list items only
        }
        return indent + 2;
    }

    /** Trailing " # comment" of a line, kept across a value replace. */
    private static String trailingComment(String line) {
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\'' && !inDouble) inSingle = !inSingle;
            else if (c == '"' && !inSingle) inDouble = !inDouble;
            else if (c == '#' && !inSingle && !inDouble && i > 0
                    && line.charAt(i - 1) == ' ') {
                return " " + line.substring(i);
            }
        }
        return "";
    }

    private static String spaces(int n) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < n; i++) out.append(' ');
        return out.toString();
    }

    /**
     * Walk/create the path, then replace the leaf. valueLines holds one
     * scalar, or the list items when isList (leaf becomes "key:" plus
     * "- item" lines at child indent).
     */
    private static void set(List<String> lines, String[] path,
                            List<String> valueLines, boolean isList) {
        int parentIdx = -1;          // key line owning current section
        int parentIndent = -2;       // root: children at indent 0
        int sectionStart = 0;
        int sectionStop = lines.size();
        for (int depth = 0; depth < path.length; depth++) {
            int indent = parentIdx < 0 ? 0
                    : childIndent(lines, parentIdx, parentIndent, sectionStop);
            int found = -1;
            for (int i = sectionStart; i < sectionStop; i++) {
                // Duplicate keys: YAML keeps the LAST, edit that one.
                if (path[depth].equals(keyAt(lines.get(i), indent))) {
                    found = i;
                }
            }
            boolean leaf = depth == path.length - 1;
            if (found < 0) {
                // Insert at the end of the parent section, before any
                // trailing blank lines that separate it from the next.
                int insertAt = sectionStop;
                while (insertAt > sectionStart
                        && lines.get(insertAt - 1).trim().isEmpty()) {
                    insertAt--;
                }
                if (leaf) {
                    insertLeaf(lines, insertAt, indent, path[depth],
                            valueLines, isList, "");
                    return;
                }
                lines.add(insertAt, spaces(indent) + path[depth] + ":");
                found = insertAt;
            }
            if (leaf) {
                String comment = trailingComment(lines.get(found));
                // Remove only the old value lines (nested map entries,
                // list items incl. same-indent "- item" style).
                // Comment and blank lines around/inside the old value
                // are preserved - they often document the NEXT key.
                List<Integer> remove = new ArrayList<Integer>();
                for (int i = found + 1; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (blankOrComment(line)) continue;
                    int lineIndent = indentOf(line);
                    boolean listItem = line.trim().startsWith("- ")
                            || line.trim().equals("-");
                    if (lineIndent > indent
                            || (lineIndent == indent && listItem)) {
                        remove.add(i);
                    } else {
                        break;
                    }
                }
                for (int i = remove.size() - 1; i >= 0; i--) {
                    lines.remove(remove.get(i).intValue());
                }
                lines.remove(found);
                insertLeaf(lines, found, indent, path[depth],
                        valueLines, isList, comment);
                return;
            }
            // Intermediate key with an inline value ("npc-positions: {}"
            // or a stray scalar) becomes a plain section header, or the
            // children inserted below it would be invalid YAML.
            String header = lines.get(found);
            int colon = header.indexOf(':');
            String inline = colon < 0 ? ""
                    : header.substring(colon + 1).trim();
            if (!inline.isEmpty() && !inline.startsWith("#")) {
                lines.set(found, spaces(indent) + path[depth] + ":"
                        + trailingComment(header));
            }
            parentIdx = found;
            parentIndent = indent;
            sectionStart = found + 1;
            sectionStop = sectionEnd(lines, found, indent);
        }
    }

    private static void insertLeaf(List<String> lines, int at, int indent,
                                   String key, List<String> valueLines,
                                   boolean isList, String comment) {
        if (!isList) {
            lines.add(at, spaces(indent) + key + ": "
                    + valueLines.get(0) + comment);
            return;
        }
        lines.add(at, spaces(indent) + key + ":" + comment);
        for (int i = 0; i < valueLines.size(); i++) {
            lines.add(at + 1 + i,
                    spaces(indent + 2) + "- " + valueLines.get(i));
        }
    }
}
