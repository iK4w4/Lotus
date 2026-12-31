package io.github.ik4w4.lotus.enchants;

import java.util.ArrayList;
import java.util.List;

/**
 * SkyBlock-style enchant lore, shared Paper + Fabric +
 * NeoForge (compile-shared, one copy).
 *
 * ITEM lore is names only (owner verdict 2026-12-31: the old
 * Stats block was "too messy and hard to read"): blue enchant
 * pairs, bold pink Ultimate on its own line, blank, bold
 * rarity footer. No stat text on the item at all - Hypixel
 * SkyBlock keeps explanations off the enchant list the same
 * way; the exact plain-words numbers live on the Enchants GUI
 * cards and enchant books ({@link #statLine} wording), where
 * there is room to read them. Item lines cap at
 * {@link #ITEM_MAX_WIDTH} visible chars, well under the
 * 32-char card width, so nothing wraps or shoves the tooltip
 * sideways at default GUI scale.
 *
 * GUI/book cards keep the 32-char wrap rule: no visible line
 * over {@link #MAX_WIDTH} chars, wrapped at word boundaries.
 */
public final class EnchantLore {
    private EnchantLore() {}

    /** Max visible chars per GUI/book card line (codes excluded). */
    public static final int MAX_WIDTH = 32;

    /** Max visible chars per ITEM lore line: pairs that would
     *  pass this split into singles instead of widening. */
    public static final int ITEM_MAX_WIDTH = 28;

    /** Visible length: & / section colour codes excluded. */
    public static int visibleLength(String line) {
        if (line == null) return 0;
        int n = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '&' || c == '\u00a7') && i + 1 < line.length()
                    && "0123456789abcdefklmnorxABCDEFKLMNORX"
                            .indexOf(line.charAt(i + 1)) >= 0) {
                i++;
                continue;
            }
            n++;
        }
        return n;
    }

    /**
     * Wrap one lore line to {@link #MAX_WIDTH} visible chars at
     * word boundaries. Leading colour codes repeat on every
     * continuation line so wrapped text keeps its colour.
     */
    public static List<String> wrap(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null || line.isEmpty()) {
            out.add(line == null ? "" : line);
            return out;
        }
        if (visibleLength(line) <= MAX_WIDTH) {
            out.add(line);
            return out;
        }
        String prefix = "";
        int p = 0;
        while (p + 1 < line.length()
                && (line.charAt(p) == '&' || line.charAt(p) == '\u00a7')
                && "0123456789abcdefklmnorxABCDEFKLMNORX"
                        .indexOf(line.charAt(p + 1)) >= 0) {
            prefix += line.substring(p, p + 2);
            p += 2;
        }
        String[] words = line.substring(p).split(" ");
        StringBuilder cur = new StringBuilder(prefix);
        int curLen = 0;
        for (String word : words) {
            int wlen = visibleLength(word);
            if (curLen > 0 && curLen + 1 + wlen > MAX_WIDTH) {
                out.add(cur.toString());
                cur = new StringBuilder(prefix);
                curLen = 0;
            }
            if (curLen > 0) { cur.append(' '); curLen++; }
            cur.append(word);
            curLen += wlen;
        }
        if (curLen > 0) out.add(cur.toString());
        return out;
    }

    /** Wrap every line; blanks stay blank. */
    public static List<String> wrapAll(List<String> lore) {
        List<String> out = new ArrayList<String>();
        if (lore != null) {
            for (String line : lore) out.addAll(wrap(line));
        }
        return out;
    }

    /**
     * Plain-words stat line for GUI cards and enchant books
     * only - never rendered on the item itself. Gray label,
     * green values (gold Coins), no abbreviations, exact
     * numbers. GUI effect() is this line with codes stripped.
     */
    public static String statLine(EnchantDef def, double value,
                                  double extra) {
        String v = EnchantMath.trimNumber(value);
        String x = EnchantMath.trimNumber(extra);
        switch (def) {
            case LIFESTEAL:
                return "&7Healing: &a" + v + "% &7of damage (cap &a"
                        + x + "&7)";
            case CRITICAL:
                return "&7Critical: &a" + v + "%&7 chance, &a+" + x
                        + "% &7damage";
            case FIRST_STRIKE:
                return "&7First hit: &a+" + v + "% &7damage";
            case GIANT_KILLER:
                return "&7Giant Killer: &a+" + v + "% &7damage per"
                        + " 1% health lead (cap &a+" + x + "%&7)";
            case EXECUTE:
                return "&7Execute: up to &a+" + v + "% &7damage as"
                        + " target health falls";
            case THUNDERLORD:
                return "&7Lightning: &a+" + v + " &7damage every &a"
                        + x + " &7hits";
            case VENOM:
                return "&7Poison " + EnchantMath.roman((int) extra)
                        + " &7for &a" + v + " &7seconds";
            case EXPERIENCE:
                return "&7Experience: &a+" + v + "% &7gained";
            case SCAVENGER:
                return "&7Coins: &6+" + v + " &7per kill";
            case LOOTING_PLUS:
                return "&7Duplicate drop: &a" + v + "% &7chance";
            case COMBO:
                return "&7Combo: &a+" + v + "% &7damage per stack"
                        + " (max &a" + x + " &7stacks)";
            case SOUL_EATER:
                return "&7Soul charge: &a+" + v + "% &7health"
                        + " (cap &a" + x + "&7)";
            case CHIMERA:
                return "&7Chimera: &a+" + v + "% &7damage per"
                        + " enchant (cap &a+" + x + "%&7)";
            case FATAL_TEMPO:
                return "&7Attack speed: &a+" + v + "% &7per stack"
                        + " (max &a" + x + " &7stacks)";
            case INFERNO:
                return "&7Ignite: &a" + v + " &7seconds every &a"
                        + x + " &7hits";
            case SWARM:
                return "&7Swarm: &a+" + v + "% &7damage per nearby"
                        + " mob (cap &a+" + x + "%&7)";
            case ONE_FOR_ALL:
                return "&7Damage: &a+" + v + "% &7(solo only)";
            case LEGION:
                return "&7Legion: &a+" + v + "% &7damage per player"
                        + " and armor piece (cap &a+" + x + "%&7)";
            case LAST_STAND:
                return "&7Last Stand: &a-" + v + "% &7damage taken"
                        + " per piece at low health (cap &a" + x
                        + "%&7)";
            case FORTUNE_SOUL:
                return "&7Duplicate drop: &a" + v + "% &7chance";
            case REPLENISH:
                return "&7Crops replant from your seeds";
            case GROWTH:
                return "&7Health: &a+" + v + " &7per armor piece";
            case PROTECTION_PLUS:
                return "&7Damage taken: &a-" + v + "% &7per armor"
                        + " piece (cap &a" + x + "%&7)";
            case FEATHER_FALLING_PLUS:
                return "&7Fall damage: &a-" + v + "% &7(cap &a" + x
                        + "%&7)";
            case DEPTH_STRIDER_PLUS:
                return "&7Swim speed: &a+" + v + "%";
            case SUGAR_RUSH:
                return "&7Speed " + EnchantMath.roman((int) value)
                        + " &7while sprinting";
            case WISDOM:
                return "&7Experience: &a+" + v + "% &7per armor"
                        + " piece (cap &a+" + x + "%&7)";
            case THORNS_PLUS:
                return "&7Reflect: &a" + v + "% &7damage per armor"
                        + " piece (cap &a" + x + "%&7)";
            default: return "";
        }
    }

    /**
     * Short exact effect text for GUI cards: the stat line with
     * colour codes stripped, so cards and item lore can never
     * word the same effect two ways.
     */
    public static String effect(EnchantDef def, double value,
                                double extra) {
        return stripCodes(statLine(def, value, extra));
    }

    /** Remove & colour codes (visible text only). */
    public static String stripCodes(String line) {
        if (line == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '&' || c == '\u00a7') && i + 1 < line.length()
                    && "0123456789abcdefklmnorxABCDEFKLMNORX"
                            .indexOf(line.charAt(i + 1)) >= 0) {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    /** Default secondary number ({extra}) matching config.yml. */
    public static double defaultExtra(EnchantDef def) {
        switch (def) {
            case LIFESTEAL: return 4;
            case CRITICAL: return 50;
            case GIANT_KILLER: return 100;
            case THUNDERLORD: return 3;
            case VENOM: return 1;
            case COMBO: return 10;
            case SOUL_EATER: return 40;
            case PROTECTION_PLUS: return 60;
            case FEATHER_FALLING_PLUS: return 75;
            case WISDOM: return 100;
            case THORNS_PLUS: return 25;
            case CHIMERA: return 30;
            case FATAL_TEMPO: return 5;
            case INFERNO: return 5;
            case SWARM: return 60;
            case LEGION: return 15;
            case LAST_STAND: return 40;
            default: return 0;
        }
    }

    /** Poison level shown for Venom at a tier (I, II, then III). */
    public static int venomLevel(int tier) {
        return tier <= 0 ? 0 : Math.min(2, tier - 1) + 1;
    }

    /**
     * Pair lore singles two per line ONLY when the joined line
     * fits {@link #MAX_WIDTH} visible chars; a pair that would
     * overflow splits into two lines (never one long line).
     */
    public static List<String> pairLines(List<String> singles,
                                         String separator) {
        return pairLines(singles, separator, MAX_WIDTH);
    }

    /** Pair singles two per line within {@code maxWidth}. */
    public static List<String> pairLines(List<String> singles,
                                         String separator,
                                         int maxWidth) {
        List<String> out = new ArrayList<String>();
        if (singles == null) return out;
        String pending = null;
        for (String single : singles) {
            if (pending == null) {
                pending = single;
            } else if (visibleLength(pending)
                    + visibleLength(separator)
                    + visibleLength(single) <= maxWidth) {
                out.add(pending + separator + single);
                pending = null;
            } else {
                out.add(pending);
                pending = single;
            }
        }
        if (pending != null) out.add(pending);
        return out;
    }

    /** Short footer: rarity + category only, no applies list. */
    public static String footer(EnchantDef def, String category) {
        return def.rarity.color + "&l" + def.rarity.display
                + " &7\u2022 " + category;
    }

    // ---------- item rarity by enchant count (SkyBlock colours) --
    // Hypixel SkyBlock rarity ladder/colours: Common &f white,
    // Uncommon &a green, Rare &9 blue, Epic &5 dark purple,
    // Legendary &6 gold, Mythic &d light purple, Divine &b aqua,
    // Special &c red. Lotus item rarity is earned by enchant
    // count (owner rule): 0 Common, 1-2 Rare, 3-4 Epic,
    // 5-7 Legendary, 8+ Mythic. An Ultimate counts as 2 (it is
    // the strongest single enchant; One For All alone is Epic,
    // 6 + Ultimate reaches Mythic). Vanilla enchants do not
    // count: only Lotus enchants move Lotus rarity.
    public enum ItemRarity {
        COMMON("&f", "Common"),
        RARE("&9", "Rare"),
        EPIC("&5", "Epic"),
        LEGENDARY("&6", "Legendary"),
        MYTHIC("&d", "Mythic");
        public final String color;
        public final String display;
        ItemRarity(String color, String display) {
            this.color = color; this.display = display;
        }
    }

    /** Rarity score: normal enchants + 2 for an Ultimate. */
    public static int rarityScore(
            java.util.Map<EnchantDef, Integer> enchants) {
        int score = 0;
        if (enchants != null) {
            for (java.util.Map.Entry<EnchantDef, Integer> e
                    : enchants.entrySet()) {
                if (e.getValue() == null
                        || e.getValue().intValue() <= 0) continue;
                score += e.getKey().isUltimate() ? 2 : 1;
            }
        }
        return score;
    }

    /** Item rarity from the enchant set (count rule above). */
    public static ItemRarity itemRarity(
            java.util.Map<EnchantDef, Integer> enchants) {
        int score = rarityScore(enchants);
        // Ultimate floor: an Ultimate alone (One For All) is
        // Epic, never undersold as Rare.
        if (enchants != null) {
            for (EnchantDef def : enchants.keySet()) {
                if (def.isUltimate() && score < 3) score = 3;
            }
        }
        if (score >= 8) return ItemRarity.MYTHIC;
        if (score >= 5) return ItemRarity.LEGENDARY;
        if (score >= 3) return ItemRarity.EPIC;
        if (score >= 1) return ItemRarity.RARE;
        return ItemRarity.COMMON;
    }

    /** SkyBlock enchant line colour: normal blue, Ultimate
     *  bold pink (Hypixel: regular = blue text, ultimate =
     *  bold pink text below the stats). */
    public static String enchantLine(EnchantDef def, int tier) {
        return (def.isUltimate() ? "&d&l" : "&9") + def.display
                + " " + EnchantMath.roman(tier);
    }

    /** Pretty material name: NETHERITE_AXE -> Netherite Axe. */
    public static String prettyName(String material) {
        if (material == null || material.isEmpty()) return "Gear";
        String[] parts = material.toLowerCase(
                java.util.Locale.ROOT).split("_");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(part.charAt(0)));
            out.append(part.substring(1));
        }
        return out.toString();
    }

    /**
     * The item lore block, names only: normal enchants blue,
     * comma-paired within ITEM_MAX_WIDTH, the Ultimate bold
     * pink on its own line last, blank, bold rarity + gear
     * footer in the item-rarity colour. No Stats section, no
     * stat lines - exact numbers live on GUI cards/books.
     * His maxed axe (8 normal + Ultimate) renders 8 lore
     * lines, max 27 visible chars (snapshot-tested).
     */
    public static List<String> loreBlock(
            java.util.Map<EnchantDef, Integer> enchants,
            String material) {
        List<String> lines = new ArrayList<String>();
        if (enchants == null || enchants.isEmpty()) return lines;
        List<String> names = new ArrayList<String>();
        String ultimate = null;
        for (java.util.Map.Entry<EnchantDef, Integer> e
                : EnchantMath.ordered(enchants).entrySet()) {
            String line = enchantLine(e.getKey(),
                    e.getValue().intValue());
            if (e.getKey().isUltimate()) ultimate = line;
            else names.add(line);
        }
        lines.addAll(pairLines(names, "&7, ", ITEM_MAX_WIDTH));
        if (ultimate != null) lines.add(ultimate);
        ItemRarity rarity = itemRarity(enchants);
        lines.add("");
        lines.add(rarity.color + "&l"
                + rarity.display.toUpperCase(java.util.Locale.ROOT)
                + " " + EnchantMath.gearTypeName(material));
        return lines;
    }

    /**
     * True for a Lotus rarity footer line in ANY casing
     * ("ULTIMATE CHESTPLATE", "Legendary Sword", "MYTHIC AXE").
     * The old strip patterns were case-sensitive against the
     * uppercase footer, so duplicated footers survived every
     * refresh as "foreign" lore. Refresh must strip these
     * anywhere, any number of times: lore rebuild is idempotent.
     */
    public static boolean isFooterLine(String plain) {
        if (plain == null) return false;
        String t = plain.trim().toUpperCase(java.util.Locale.ROOT);
        String[] rarities = {"COMMON", "UNCOMMON", "RARE", "EPIC",
                "LEGENDARY", "MYTHIC", "ULTIMATE", "DIVINE",
                "SPECIAL"};
        String[] types = {"SWORD", "AXE", "PICKAXE", "SHOVEL",
                "HOE", "HELMET", "CHESTPLATE", "LEGGINGS",
                "BOOTS", "TRIDENT", "MACE", "SPEAR", "BOW",
                "CROSSBOW", "ELYTRA", "BOOK", "GEAR"};
        for (String r : rarities) {
            if (!t.startsWith(r + " ")) continue;
            String rest = t.substring(r.length() + 1).trim();
            for (String type : types) {
                if (rest.equals(type)) return true;
            }
        }
        return false;
    }

    /**
     * True for any line Lotus renders or ever rendered in the
     * enchant lore block (plain text, codes stripped): footer,
     * enchant name lines/pairs, legacy bullet lines, and the
     * retired Stats block (header, stat lines, wrapped tails)
     * so old items refresh clean. Foreign lore that happens to
     * match is treated as ours: reserved wording.
     */
    public static boolean isLotusLoreLine(String plain) {
        if (plain == null) return false;
        String t = plain.trim();
        if (t.isEmpty()) return false;
        if (isFooterLine(t) || t.equals("Stats:")
                || t.startsWith("✦ ")) return true;
        for (EnchantDef def : EnchantDef.values()) {
            if (t.startsWith(def.display + " ")
                    || t.contains(", " + def.display + " ")) {
                return true;
            }
        }
        String[] statPrefixes = {"Healing:", "Critical:",
                "First hit:", "Giant Killer:", "Execute:",
                "Lightning:", "Poison ", "Experience:", "Coins:",
                "Duplicate drop:", "Combo:", "Soul charge:",
                "Chimera:", "Attack speed:", "Ignite:", "Swarm:",
                "Damage:", "Legion:", "Last Stand:",
                "Crops replant", "Health:", "Damage taken:",
                "Fall damage:", "Swim speed:", "Speed ",
                "Reflect:"};
        for (String prefix : statPrefixes) {
            if (t.startsWith(prefix)) return true;
        }
        // Wrapped continuation tails of the retired Stats block
        // (pre-2026-12-31 items): without these, a wrapped stat
        // line's tail survived refresh as foreign lore on the
        // mod platforms, which strip by wording, not stored PDC.
        if (t.equals("damage") || t.equals("target health falls")
                || t.startsWith("1% health lead")
                || t.startsWith("piece (cap")
                || t.startsWith("and armor piece")
                || t.startsWith("enchant (cap")
                || t.startsWith("mob (cap")
                || t.startsWith("health (cap")
                || (t.startsWith("(max ") && t.endsWith("stacks)"))
                || (t.startsWith("(cap ") && t.endsWith(")"))) {
            return true;
        }
        return false;
    }
}
