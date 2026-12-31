package io.github.ik4w4.lotus.enchants;

/**
 * Local text helper (no Core dependency beyond what already existed):
 * '&' legacy codes plus hex colours as &#RRGGBB (and &x&R&R&G&G&B&B),
 * translated to section-sign sequences both server tiers accept.
 * Pure logic, unit-tested. Invalid codes are left literal.
 */
public final class EnchantsText {
    private static final char SECTION = '§';
    private static final String CODES = "0123456789abcdefklmnor";

    private EnchantsText() { }

    public static String color(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                // &#RRGGBB
                if (next == '#' && i + 8 <= text.length() && isHex(text, i + 2, 6)) {
                    out.append(SECTION).append('x');
                    for (int j = 0; j < 6; j++) {
                        out.append(SECTION).append(Character.toLowerCase(text.charAt(i + 2 + j)));
                    }
                    i += 7;
                    continue;
                }
                char lower = Character.toLowerCase(next);
                if (lower == 'x' || CODES.indexOf(lower) >= 0) {
                    out.append(SECTION).append(lower);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    /** True when text[start..start+len) is all hex digits. */
    public static boolean isHex(String text, int start, int len) {
        if (text == null || start < 0 || start + len > text.length()) return false;
        for (int i = start; i < start + len; i++) {
            char c = text.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    /** Replace {name} placeholders from alternating key/value pairs. */
    public static String fill(String template, Object... pairs) {
        if (template == null) return "";
        String out = template;
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                if (pairs[i] == null) continue;
                out = out.replace("{" + pairs[i] + "}",
                        pairs[i + 1] == null ? "" : String.valueOf(pairs[i + 1]));
            }
        }
        return out;
    }

    /** Remove section-sign colour sequences (for plain-text contexts). */
    public static String strip(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == SECTION && i + 1 < text.length()) { i++; continue; }
            out.append(text.charAt(i));
        }
        return out.toString();
    }
}
