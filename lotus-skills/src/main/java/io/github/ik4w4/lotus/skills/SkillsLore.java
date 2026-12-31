package io.github.ik4w4.lotus.skills;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure lore shaping for Skills GUI cards (docs/LORE-STANDARD.md):
 * tier pips, category footers, visible-length measurement and an
 * idempotent footer rebuild. Skills have no item rarity, so the
 * footer is the category alone, in the card's category colour.
 * No Bukkit: unit-tested. The mod build mirrors this wording and
 * these helpers in SkillsModule (identical player-facing text).
 */
public final class SkillsLore {
    private SkillsLore() { }

    /** Every footer this module can stamp, for rebuild cleanup. */
    private static final String[] FOOTERS = {
            "SKILL", "SKILL PRIZE", "DAILY QUEST", "WEEKLY QUEST",
            "JOB", "LOGIN STREAK", "QUEST RESET",
            "COMMON \u00b7 KEY", "COMMON KEY"};

    /** Visible characters: colour codes (& and section-sign) removed. */
    public static String visible(String line) {
        if (line == null) return "";
        StringBuilder out = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\u00a7' && i + 1 < line.length()) { i++; continue; }
            if (c == '&' && i + 1 < line.length()) {
                char next = line.charAt(i + 1);
                if (next == '#' && i + 7 < line.length()
                        && SkillsText.isHex(line, i + 2, 6)) {
                    i += 7; continue;
                }
                if ("0123456789abcdefklmnorx"
                        .indexOf(Character.toLowerCase(next)) >= 0) {
                    i++; continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    public static boolean fits(String line) {
        return visible(line).length() <= 32;
    }

    public static boolean allFit(List<String> lore) {
        if (lore == null) return true;
        for (String line : lore) if (!fits(line)) return false;
        return true;
    }

    /** Filled pips in the category colour, empty pips grey. */
    public static String pips(int filled, int total, String color) {
        int safeTotal = Math.max(1, total);
        int safeFilled = Math.max(0, Math.min(safeTotal, filled));
        StringBuilder out = new StringBuilder();
        if (safeFilled > 0) {
            out.append(color == null ? "&f" : color);
            for (int i = 0; i < safeFilled; i++) out.append('\u25c6');
        }
        if (safeFilled < safeTotal) {
            out.append("&7");
            for (int i = safeFilled; i < safeTotal; i++) out.append('\u25c7');
        }
        return out.toString();
    }

    /**
     * Six skill pips across the whole level range: at the shipped
     * maximum of 60 a pip fills every 10 levels (level 10 = one,
     * 30 = three, 60 = six; level 1 = none).
     */
    public static String skillPips(int level, int maxLevel, String color) {
        int max = Math.max(1, maxLevel);
        int filled = Math.max(0, Math.min(6, level * 6 / max));
        return pips(filled, 6, color);
    }

    /** Daily quest difficulty pips: Easy one, Medium two, Hard three. */
    public static String questPips(int tier, String color) {
        return pips(tier + 1, 3, color);
    }

    /** Streak pips across one reward cycle (shipped cycle: 7 days). */
    public static String streakPips(int day, int cycleDays, String color) {
        int total = Math.max(1, Math.min(10, cycleDays));
        return pips(Math.min(day, total), total, color);
    }

    public static String footer(String color, String category) {
        return (color == null ? "&7" : color) + "&l" + category;
    }

    private static boolean isFooter(String line) {
        String plain = visible(line).trim().toUpperCase(Locale.ROOT);
        for (String footer : FOOTERS) if (footer.equals(plain)) return true;
        return false;
    }

    /**
     * Stamp the category footer last, stripping every old footer
     * (any casing, duplicated or not) and trailing blanks first.
     * Refreshing the same card any number of times therefore
     * yields identical lore: the rebuild is idempotent.
     */
    public static List<String> withFooter(List<String> lore, String footer) {
        List<String> out = new ArrayList<String>();
        if (lore != null) {
            for (String line : lore) {
                if (!isFooter(line)) out.add(line);
            }
        }
        while (!out.isEmpty()
                && visible(out.get(out.size() - 1)).trim().isEmpty()) {
            out.remove(out.size() - 1);
        }
        if (!out.isEmpty()) out.add("");
        out.add(footer);
        return out;
    }
}
