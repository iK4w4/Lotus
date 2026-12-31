package io.github.ik4w4.lotus.chance;

/**
 * Pure text helper, no Bukkit: legacy '&' codes plus hex "&#RRGGBB".
 * Hex becomes the section-sign x-sequence every 1.16+ client renders
 * (section x, then each hex digit prefixed with a section sign), so one
 * code path serves classic and modern. Invalid hex is left literal so a
 * config typo is visible instead of silently eating text.
 */
public final class ChanceText {
    public static final char SECTION = '§';
    private static final String CODES = "0123456789abcdefklmnorABCDEFKLMNOR";

    private ChanceText() {}

    public static String color(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                // &#RRGGBB
                if (text.charAt(i + 1) == '#' && isHex(text, i + 2, 6)) {
                    out.append(SECTION).append('x');
                    for (int j = 0; j < 6; j++) {
                        out.append(SECTION)
                           .append(Character.toLowerCase(text.charAt(i + 2 + j)));
                    }
                    i += 7;
                    continue;
                }
                char code = text.charAt(i + 1);
                if (CODES.indexOf(code) >= 0) {
                    out.append(SECTION).append(Character.toLowerCase(code));
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static boolean isHex(String text, int start, int length) {
        if (start + length > text.length()) return false;
        for (int i = start; i < start + length; i++) {
            char c = text.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    /** True when the text carries a well-formed &#RRGGBB sequence. */
    public static boolean hasHex(String text) {
        if (text == null) return false;
        for (int i = 0; i + 8 <= text.length(); i++) {
            if (text.charAt(i) == '&' && text.charAt(i + 1) == '#'
                    && isHex(text, i + 2, 6)) return true;
        }
        return false;
    }

    /** Strip section-sign colour codes (for plain names in lore). */
    public static String strip(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == SECTION && i + 1 < text.length()) { i++; continue; }
            out.append(text.charAt(i));
        }
        return out.toString();
    }

    /** {key} substitution; pairs are key,value,key,value. Nulls become "". */
    public static String apply(String text, String... replacements) {
        if (text == null) return "";
        String out = text;
        if (replacements == null) return out;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            if (replacements[i] == null) continue;
            out = out.replace("{" + replacements[i] + "}",
                    replacements[i + 1] == null ? "" : replacements[i + 1]);
        }
        return out;
    }
}
