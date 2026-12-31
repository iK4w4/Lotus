package io.github.ik4w4.lotus.chance;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Plain-words lore for every Chance GUI card and key item
 * (docs/LORE-STANDARD.md): title colour = rarity, tier pips,
 * one plain stat per line, odds as percent + 1-in-X, click
 * line, blank, bold rarity/category footer. No abbreviations:
 * average return (share of the price/bet paid back over time),
 * average prize (mean value of one open), balance.
 * Every line fits 32 visible chars; long amounts split the
 * label and the value onto two lines instead of shrinking
 * the exact number. The mod port carries identical wording.
 */
public final class ChanceLore {
    public static final int MAX_WIDTH = 32;

    private ChanceLore() {}

    /** Crate tier colour: Common white, Rare blue, Epic dark
     *  purple, Legendary gold, Mythic light purple, Divine aqua. */
    public static String tierColor(String tierId) {
        if (tierId == null) return "&f";
        switch (tierId.toLowerCase(Locale.ROOT)) {
            case "rare": return "&9";
            case "epic": return "&5";
            case "legendary": return "&6";
            case "mythic": return "&d";
            case "divine": return "&b";
            default: return "&f";
        }
    }

    /** Gamble game title colour, same on hub/page/stats. */
    public static String gameColor(String game) {
        if (ChanceMath.GAME_COINFLIP.equals(game)) return "&6";
        if (ChanceMath.GAME_DICE.equals(game)) return "&f";
        if (ChanceMath.GAME_SLOTS.equals(game)) return "&e";
        if (ChanceMath.GAME_ROULETTE.equals(game)) return "&c";
        return "&d"; // jackpot
    }

    /** Tier pips, e.g. rank 1 (Rare) of 6: two filled, four empty. */
    public static String pips(int rank, int tiers) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < tiers; i++) {
            out.append(i <= rank ? '●' : '○');
        }
        return out.toString();
    }

    public static String pipsLine(String color, int rank, int tiers) {
        return color + pips(rank, tiers)
                + " &7(" + (rank + 1) + "/" + tiers + ")";
    }

    /** Bold rarity/category footer in the rarity colour. */
    public static String footer(String color, String text) {
        return color + "&l" + text;
    }

    /** Visible length: colour codes (&x and section-x) stripped. */
    public static int visible(String line) {
        if (line == null) return 0;
        int n = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < line.length()
                    && isCode(line.charAt(i + 1))) {
                i++;
                continue;
            }
            if (c == '&' && i + 7 < line.length()
                    && line.charAt(i + 1) == '#') {
                i += 7;
                continue;
            }
            n++;
        }
        return n;
    }

    private static boolean isCode(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F') || "kKlLmMnNoOrR".indexOf(c) >= 0;
    }

    /** Plain text of a lore line, colour codes stripped. */
    public static String plain(String line) {
        if (line == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < line.length()
                    && isCode(line.charAt(i + 1))) {
                i++;
                continue;
            }
            if (c == '&' && i + 7 < line.length()
                    && line.charAt(i + 1) == '#') {
                i += 7;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    /**
     * One Coins stat, exact at any size: a single line when it
     * fits 32 visible chars, otherwise the label and the value
     * on separate lines (a 100T balance stays exact).
     */
    public static List<String> coinsLines(String label,
                                          String formattedValue,
                                          String valueColor) {
        String one = "&7" + label + ": " + valueColor
                + formattedValue + " Coins";
        List<String> out = new ArrayList<String>();
        if (visible(one) <= MAX_WIDTH) {
            out.add(one);
        } else {
            out.add("&7" + label + ":");
            out.add(valueColor + formattedValue + " Coins");
        }
        return out;
    }

    public static List<String> coinsLines(String label,
                                          String formattedValue) {
        return coinsLines(label, formattedValue, "&6");
    }

    /** "Win chance: 16.667% (1 in 6)" from preformatted parts. */
    public static String chanceLine(String label, String percent,
                                    String oneInX) {
        return "&7" + label + ": &f" + percent + "% &7(" + oneInX + ")";
    }

    /** "Average return: 92.593%" (share paid back over time). */
    public static String averageReturnLine(String percent) {
        return "&7Average return: &f" + percent + "%";
    }

    /**
     * Old config templates keep working but read plain: the
     * jargon labels from before the lore rework are rewritten
     * in place, placeholders and colours untouched.
     */
    public static String plainWords(String line) {
        if (line == null) return "";
        String out = line;
        out = out.replace("Avg return", "Average prize:");
        out = out.replace("Average return &", "Average prize: &");
        out = out.replace("RTP", "Average return:");
        out = out.replace("EV ", "Average prize: ");
        out = out.replace("Bal ", "Balance: ");
        out = out.replace("Odds ", "Chance: ");
        out = out.replace("House/100", "House keeps per 100:");
        out = out.replace("Beat key ", "Beat key price: ");
        out = out.replace("avg value", "average value");
        out = out.replace("avg:", "average prize:");
        return out;
    }

    /**
     * Wrap one lore line to 32 visible chars at word breaks,
     * carrying the line's leading colour onto continuations.
     * A single word longer than the width stays whole (exact
     * numbers are never cut); builders split those first.
     */
    public static List<String> wrap(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null || visible(line) <= MAX_WIDTH) {
            out.add(line == null ? "" : line);
            return out;
        }
        String lead = leadingCodes(line);
        String[] words = line.split(" ");
        StringBuilder cur = new StringBuilder();
        for (String word : words) {
            if (cur.length() == 0) {
                cur.append(word);
            } else if (visible(cur.toString()) + 1
                    + visible(word) <= MAX_WIDTH) {
                cur.append(' ').append(word);
            } else {
                out.add(cur.toString());
                cur = new StringBuilder(lead).append(word);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    public static List<String> wrapAll(List<String> lines) {
        List<String> out = new ArrayList<String>();
        if (lines != null) {
            for (String line : lines) out.addAll(wrap(line));
        }
        return out;
    }

    private static String leadingCodes(String line) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i + 1 < line.length()
                && (line.charAt(i) == '&' || line.charAt(i) == '§')
                && isCode(line.charAt(i + 1))) {
            out.append(line.charAt(i)).append(line.charAt(i + 1));
            i += 2;
        }
        return out.length() == 0 ? "&7" : out.toString();
    }

    /** True for a rarity/category footer in any casing. */
    public static boolean isFooter(String line) {
        String p = plain(line).trim().toUpperCase(Locale.ROOT);
        p = p.replace("✦", "").trim();
        String[] rarities = {"COMMON", "RARE", "EPIC", "LEGENDARY",
                "MYTHIC", "DIVINE"};
        for (String r : rarities) {
            if (p.equals(r) || p.startsWith(r + " ·")
                    || p.startsWith(r + " •")) {
                return true;
            }
        }
        return p.endsWith("· GAMBLE") || p.endsWith("· STATS")
                || p.endsWith("· CRATE") || p.endsWith("· CRATE KEY")
                || p.endsWith("· CRATE LOOT")
                || p.equals("KEY EXCHANGE");
    }

    private static boolean isPips(String line) {
        String p = plain(line).trim();
        return p.startsWith("●") || p.startsWith("○");
    }

    /**
     * Idempotent lore rebuild: every old footer (any casing),
     * pips line, blank and duplicate of a fresh line is stripped
     * anywhere, custom lines are kept once, then the fresh
     * standard lines are appended. Rebuilding the result again
     * gives identical lore, so refresh never duplicates.
     */
    public static List<String> rebuild(List<String> existing,
                                       List<String> fresh) {
        List<String> out = new ArrayList<String>();
        java.util.Set<String> freshPlain =
                new java.util.HashSet<String>();
        if (fresh != null) {
            for (String line : fresh) {
                freshPlain.add(plain(line).trim()
                        .toLowerCase(Locale.ROOT));
            }
        }
        java.util.Set<String> kept = new java.util.HashSet<String>();
        if (existing != null) {
            for (String line : existing) {
                if (line == null || plain(line).trim().isEmpty()) {
                    continue;
                }
                if (isFooter(line) || isPips(line)) continue;
                String key = plain(line).trim()
                        .toLowerCase(Locale.ROOT);
                if (freshPlain.contains(key) || !kept.add(key)) {
                    continue;
                }
                out.add(line);
            }
        }
        if (fresh != null) out.addAll(fresh);
        return out;
    }
}
