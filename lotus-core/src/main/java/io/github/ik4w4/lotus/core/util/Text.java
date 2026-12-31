package io.github.ik4w4.lotus.core.util;

import java.util.Map;

/**
 * Legacy colour text for both tiers, pure Java (no Bukkit imports, so it
 * is unit-testable and identical in both jars):
 *
 *   &amp;a &amp;l ...        classic '&amp;' codes, same set ChatColor accepts
 *   &amp;#RRGGBB        hex colour, expanded to the section-x sequence
 *                       (works on 1.16.5+ clients, both tiers)
 *
 * Placeholders: Text.fill("&amp;7{player}: {coins}", "player", name,
 * "coins", amount) or Text.fill(template, map). Unknown {placeholders}
 * are left untouched; a null value fills as empty text.
 */
public final class Text {

    private static final char SECTION = '§';
    private static final String CODES = "0123456789abcdefklmnorx";

    private Text() {
    }

    /** Translate '&amp;' codes and &amp;#RRGGBB hex colours to legacy text. */
    public static String color(String text) {
        if (text == null) {
            return "";
        }
        String hexed = expandHex(text);
        StringBuilder out = new StringBuilder(hexed.length());
        for (int i = 0; i < hexed.length(); i++) {
            char c = hexed.charAt(i);
            if (c == '&' && i + 1 < hexed.length()) {
                char code = Character.toLowerCase(hexed.charAt(i + 1));
                if (CODES.indexOf(code) >= 0) {
                    out.append(SECTION).append(code);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    /** Expand every &amp;#RRGGBB into the section-x hex sequence. Invalid hex is left as-is. */
    public static String expandHex(String text) {
        if (text == null) {
            return "";
        }
        if (text.indexOf("&#") < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) == '&' && i + 8 <= text.length()
                    && text.charAt(i + 1) == '#'
                    && isHex(text, i + 2, 6)) {
                out.append(SECTION).append('x');
                for (int j = 0; j < 6; j++) {
                    out.append(SECTION)
                            .append(Character.toLowerCase(text.charAt(i + 2 + j)));
                }
                i += 8;
            } else {
                out.append(text.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    private static boolean isHex(String text, int start, int length) {
        for (int i = start; i < start + length; i++) {
            char c = text.charAt(i);
            boolean ok = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Fill {placeholders} from key/value pairs:
     *   Text.fill("{player} has {coins}", "player", name, "coins", 100)
     * Values are String.valueOf'd; null becomes "". A trailing key with
     * no value is ignored. Colour codes are NOT translated here.
     */
    public static String fill(String template, Object... keyValues) {
        if (template == null) {
            return "";
        }
        String out = template;
        if (keyValues != null) {
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                if (keyValues[i] == null) {
                    continue;
                }
                Object value = keyValues[i + 1];
                out = out.replace("{" + keyValues[i] + "}",
                        value == null ? "" : String.valueOf(value));
            }
        }
        return out;
    }

    /** Fill {placeholders} from a map. Unknown placeholders stay as-is. */
    public static String fill(String template, Map<String, ?> values) {
        if (template == null) {
            return "";
        }
        if (values == null || values.isEmpty()) {
            return template;
        }
        String out = template;
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            Object value = entry.getValue();
            out = out.replace("{" + entry.getKey() + "}",
                    value == null ? "" : String.valueOf(value));
        }
        return out;
    }

    /**
     * Fill {placeholders} then colourise, the usual message pipeline:
     * Text.render("&amp;7{player}: &amp;6{coins}", "player", name, "coins", 5).
     */
    public static String render(String template, Object... keyValues) {
        return color(fill(template, keyValues));
    }

    /** Map form of {@link #render(String, Object...)}. */
    public static String render(String template, Map<String, ?> values) {
        return color(fill(template, values));
    }

    /**
     * Strip '&amp;' codes, &amp;#RRGGBB hex and section-sign codes,
     * leaving plain text (logs, search, length checks). A '&amp;'
     * that is not a colour code is kept.
     */
    public static String strip(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 8 <= text.length()
                    && text.charAt(i + 1) == '#' && isHex(text, i + 2, 6)) {
                i += 7;
                continue;
            }
            if ((c == '&' || c == SECTION) && i + 1 < text.length()
                    && CODES.indexOf(Character.toLowerCase(text.charAt(i + 1))) >= 0) {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    /** Hard GUI-card lore cap (docs/GUI-STANDARD.md). */
    public static final int MAX_LORE_LINES = 8;

    /**
     * Compact GUI lore (docs/GUI-STANDARD.md): at most one blank
     * line (the last one, so the blank before the rarity footer
     * wins over a mid-lore blank), never leading/trailing, exact
     * duplicate lines dropped (a repeated click hint / YOU WON
     * keeps its last copy, next to the footer), and at most
     * {@link #MAX_LORE_LINES} lines total. Over-long assembled lore
     * (custom config descriptions) drops middle detail lines and
     * reserves the footer block - click hint + blank + footer
     * when present, else blank + footer, else the last line - so
     * the click hint and rarity footer always survive the cap.
     * Item lore that is not a GUI card (enchanted-item stat
     * blocks) does not use this.
     */
    public static java.util.List<String> compactLore(
            java.util.List<String> lore) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (lore == null) return out;
        // The one kept blank is the last blank with real lines on
        // both sides (normally the blank before the footer).
        int keepBlank = -1;
        boolean seenReal = false;
        for (int i = 0; i < lore.size(); i++) {
            if (isBlankLine(lore.get(i))) {
                if (seenReal) keepBlank = i;
            } else {
                seenReal = true;
            }
        }
        // A kept blank must still have a real line after it.
        if (keepBlank >= 0) {
            boolean realAfter = false;
            for (int i = keepBlank + 1; i < lore.size(); i++) {
                if (!isBlankLine(lore.get(i))) { realAfter = true; break; }
            }
            if (!realAfter) keepBlank = -1;
        }
        for (int i = 0; i < lore.size(); i++) {
            String line = lore.get(i);
            if (isBlankLine(line)) {
                if (i == keepBlank && !out.isEmpty()) out.add("");
                continue;
            }
            String key = strip(line).trim().toLowerCase(
                    java.util.Locale.ROOT);
            boolean keepLast = isClickHint(key)
                    || key.contains("you won");
            boolean duplicate = false;
            if (keepLast) {
                for (int j = i + 1; j < lore.size(); j++) {
                    if (!isBlankLine(lore.get(j)) && key.equals(
                            strip(lore.get(j)).trim().toLowerCase(
                                    java.util.Locale.ROOT))) {
                        duplicate = true;
                        break;
                    }
                }
            } else {
                for (String kept : out) {
                    if (key.equals(strip(kept).trim().toLowerCase(
                            java.util.Locale.ROOT))) {
                        duplicate = true;
                        break;
                    }
                }
            }
            if (!duplicate) out.add(line);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        if (out.size() <= MAX_LORE_LINES) return out;
        // Reserve the footer block at the tail.
        int reserve = 1;
        int tail = out.size() - 1;
        if (tail >= 1 && out.get(tail - 1).isEmpty()) {
            reserve = 2;
            if (tail >= 2 && isClickHint(strip(out.get(tail - 2))
                    .trim().toLowerCase(java.util.Locale.ROOT))) {
                reserve = 3;
            }
        } else if (tail >= 1 && isClickHint(strip(out.get(tail - 1))
                .trim().toLowerCase(java.util.Locale.ROOT))) {
            reserve = 2;
        }
        java.util.List<String> capped =
                new java.util.ArrayList<String>(MAX_LORE_LINES);
        capped.addAll(out.subList(0, MAX_LORE_LINES - reserve));
        // Never leave a blank at the seam (the reserved blank, if
        // any, is the one blank the lore may carry).
        while (!capped.isEmpty()
                && capped.get(capped.size() - 1).isEmpty()) {
            capped.remove(capped.size() - 1);
        }
        capped.addAll(out.subList(out.size() - reserve, out.size()));
        return capped;
    }

    private static boolean isBlankLine(String line) {
        return line == null || strip(line).trim().isEmpty();
    }

    /** Stripped, lower-cased line reads as a click hint. */
    private static boolean isClickHint(String strippedLower) {
        return strippedLower.contains("click");
    }

    /** Progress bar; plain ASCII so every client font renders it. */
    public static String progressBar(double fraction, int width) {
        return progressBar(fraction, width, "|", "-");
    }
    public static String progressBar(double fraction, int width, String filledChar, String emptyChar) {
        String f = filledChar == null || filledChar.isEmpty() ? "|" : filledChar;
        String e = emptyChar == null || emptyChar.isEmpty() ? "-" : emptyChar;
        if (width <= 0) {
            return "";
        }
        double clamped = Math.max(0.0, Math.min(1.0, fraction));
        int filled = (int) Math.round(clamped * width);
        StringBuilder bar = new StringBuilder(width);
        for (int i = 0; i < width; i++) {
            bar.append(i < filled ? f : e);
        }
        return bar.toString();
    }

    /**
     * "15" for 15.0, "1.5" for 1.5, "0.45" for 0.45 (exact shop
     * discount at Level 3; one decimal misstated it as 0.5).
     * Up to two decimals, trailing zeros trimmed.
     */
    public static String trimDecimal(double value) {
        if (value == Math.floor(value) && !Double.isInfinite(value)) {
            return Long.toString(Math.round(value));
        }
        String text = String.format(java.util.Locale.ROOT,
                "%.2f", value);
        return text.replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
