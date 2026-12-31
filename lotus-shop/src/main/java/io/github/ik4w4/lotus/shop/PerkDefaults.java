package io.github.ik4w4.lotus.shop;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in default perk table (24 perks, 6 per category, tiers
 * I/II/III/IV/V). config.yml mirrors this table and wins wherever it
 * sets a value; these defaults fill gaps and drive migration in
 * ShopCatalog.loadPerks: a pre-V config (legacy single-price list, or
 * a tiers I..III list without perks.config-version: 2) gains tiers
 * IV/V and the new perks in memory, owned tiers preserved exactly.
 * A config-version: 2 list is respected exactly, so deleting an
 * entry there really removes the perk and a shorter prices: list
 * really caps its tier; enabled: false disables one perk in any
 * format (owned tier kept, effect off, buying blocked).
 *
 * Price law: II = 3x I, III = 8x I, IV = 16x I, V = 32x I (60x per
 * perk in total). Tier I..III prices of the original 17 perks are
 * unchanged, so existing owners were charged exactly what new
 * buyers pay for those tiers. Exact totals: tier I sum 155,000;
 * II 465,000; III 1,240,000; IV 2,480,000; V 4,960,000;
 * all tiers of all 24 perks = 9,156,000 Coins (Leap is the
 * one 3-tier perk: Jump Boost III max, tiers IV/V removed;
 * tier IV sum 2,432,000, tier V sum 4,864,000).
 * Base prices scale by difficulty shopPrice; perks cannot be sold:
 * pure long-term coin sink. IV/V are prestige tiers: gains shrink
 * while prices double.
 *
 * UNIQUE-OWNER RULE (2026-12-29 rework): every perk owns exactly
 * ONE mechanic. No two perks grant the same potion effect, no
 * secondary bundle effects (the old Absorption/Dolphin/Water/
 * Night/Conduit rotation is gone), and every tier gains something
 * real. Percent mechanics stack additively with skill buffs and
 * enchants where docs/EFFECT-MATRIX.md says so; potion effects
 * are perk-owned (skill milestone potions are legacy opt-in,
 * default off). A duplicate-effect detector test enforces this.
 *
 * Fall Guard is 15/30/45/60/75% - never immunity. Total fall
 * reduction from all sources caps at 75% (PerkMath.cappedFallTarget,
 * enforced in ShopService.onPlayerDamage). No perk grants Slow
 * Falling. Telekinesis is deliberately NOT a perk: Level 6 unlock.
 */
public final class PerkDefaults {
    private PerkDefaults() {}

    public static final String[] CATEGORIES =
            {"combat", "movement", "survival", "economy"};

    public static final class Def {
        public final String id, name, icon, category, desc;
        public final long[] prices;
        public final double[] values;
        public final int[] amplifiers;
        /** Potion tokens per tier, "" = none. Token: NAME[:amplifier]. */
        public final String[] effects;
        public final String[] tierDesc;

        Def(String id, String name, String icon, String category,
            String desc, long tier1, double[] values, int[] amplifiers,
            String[] effects, String[] tierDesc) {
            this(id, name, icon, category, desc,
                    PerkMath.lawPrices(tier1), values, amplifiers,
                    effects, tierDesc);
        }

        /** Explicit price table (Leap: 3 tiers, Jump III max). */
        Def(String id, String name, String icon, String category,
            String desc, long[] prices, double[] values,
            int[] amplifiers, String[] effects, String[] tierDesc) {
            this.id = id; this.name = name; this.icon = icon;
            this.category = category; this.desc = desc;
            this.prices = prices;
            this.values = values; this.amplifiers = amplifiers;
            this.effects = effects; this.tierDesc = tierDesc;
        }
    }

    private static double[] v(double a, double b, double c, double d,
                              double e) {
        return new double[]{a, b, c, d, e};
    }
    private static int[] a(int x, int y, int z, int w, int u) {
        return new int[]{x, y, z, w, u};
    }
    private static String[] s(String x, String y, String z, String w,
                              String u) {
        return new String[]{x, y, z, w, u};
    }
    private static int[] a3(int x, int y, int z) {
        return new int[]{x, y, z};
    }
    private static String[] s3(String x, String y, String z) {
        return new String[]{x, y, z};
    }
    private static final double[] NO_VALUES = new double[0];
    private static final int[] AMP01222 = a(0, 1, 2, 2, 2);
    private static final int[] AMP00000 = a(0, 0, 0, 0, 0);
    private static final String[] NO_EFFECT = s("", "", "", "", "");

    public static final List<Def> ALL = new ArrayList<Def>();
    static {
        // ---- Combat ----
        ALL.add(new Def("vampire", "&c&lVampire", "REDSTONE", "combat",
                "Heal on every mob kill.", 5000, v(2, 3, 4, 5, 6), AMP00000,
                NO_EFFECT, s("Heal 1 heart per mob kill",
                        "Heal 1.5 hearts per kill",
                        "Heal 2 hearts per mob kill",
                        "Heal 2.5 hearts per kill",
                        "Heal 3 hearts per mob kill")));
        ALL.add(new Def("armor", "&f&lArmor", "IRON_CHESTPLATE",
                "combat", "Bonus hearts refill each minute.", 8000,
                v(1, 2, 3, 4, 5), AMP00000, NO_EFFECT,
                s("+1 bonus heart",
                        "+2 bonus hearts",
                        "+3 bonus hearts",
                        "+4 bonus hearts",
                        "+5 bonus hearts")));
        ALL.add(new Def("resistance", "&f&lResistance", "SHIELD", "combat",
                "Less damage, except poison.", 8000,
                v(5, 10, 15, 20, 25), AMP00000, NO_EFFECT,
                s("Take 5% less damage", "Take 10% less damage",
                        "Take 15% less damage", "Take 20% less damage",
                        "Take 25% less damage")));
        ALL.add(new Def("second_wind", "&6&lSecond Wind",
                "TOTEM_OF_UNDYING", "combat",
                "Cheat death, then it recharges.", 12000,
                v(25, 50, 75, 85, 95), AMP00000, NO_EFFECT,
                s("25% health, back in 30 minutes",
                        "50% health, back in 20 minutes",
                        "75% health, back in 10 minutes",
                        "85% health, back in 7 minutes",
                        "95% health, back in 5 minutes")));
        ALL.add(new Def("might", "&c&lMight", "BLAZE_POWDER", "combat",
                "Hit mobs harder.", 9000, v(2, 4, 6, 8, 10), AMP00000,
                NO_EFFECT, s("+2% damage to mobs", "+4% damage to mobs",
                        "+6% damage to mobs", "+8% damage to mobs",
                        "+10% damage to mobs")));
        ALL.add(new Def("dodge", "&f&lDodge", "ENDER_PEARL", "combat",
                "Sometimes a mob hit just misses.", 9000,
                v(1, 2, 3, 4, 5), AMP00000, NO_EFFECT,
                s("1% chance a mob hit misses",
                        "2% chance a mob hit misses",
                        "3% chance a mob hit misses",
                        "4% chance a mob hit misses",
                        "5% chance a mob hit misses")));
        // ---- Movement ----
        ALL.add(new Def("swift", "&b&lSwift", "FEATHER", "movement",
                "Move faster, always on.", 4000,
                v(10, 20, 30, 40, 50), AMP00000, NO_EFFECT,
                s("+10% movement speed", "+20% movement speed",
                        "+30% movement speed", "+40% movement speed",
                        "+50% movement speed")));
        // Leap: 3 tiers only. Jump Boost III (~3.29 blocks) is
        // enough; IV/V (~4.15/5.10) removed, owners refunded.
        ALL.add(new Def("leap", "&a&lLeap", "RABBIT_FOOT", "movement",
                "Jump higher, always on.",
                new long[]{3000L, 9000L, 24000L}, NO_VALUES,
                a3(0, 1, 2), s3("JUMP:0,JUMP_BOOST:0",
                        "JUMP:1,JUMP_BOOST:1", "JUMP:2,JUMP_BOOST:2"),
                s3("Jump Boost I", "Jump Boost II",
                        "Jump Boost III")));
        ALL.add(new Def("fall_guard", "&f&lFall Guard", "SLIME_BLOCK",
                "movement",
                "Softer landings. Total cap 75%.",
                4000, v(15, 30, 45, 60, 75), AMP00000, NO_EFFECT,
                s("15% less fall damage", "30% less fall damage",
                        "45% less fall damage", "60% less fall damage",
                        "75% less fall damage")));
        ALL.add(new Def("swim_soul", "&b&lSwim Soul", "PUFFERFISH",
                "movement", "Dolphin's Grace and a swim push.",
                7000, v(10, 20, 30, 40, 50), AMP00000,
                s("DOLPHINS_GRACE:0", "DOLPHINS_GRACE:0",
                        "DOLPHINS_GRACE:0", "DOLPHINS_GRACE:0",
                        "DOLPHINS_GRACE:0"),
                s("Swim push +1% every half second",
                        "Swim push +2% every half second",
                        "Swim push +3% every half second",
                        "Swim push +4% every half second",
                        "Swim push +5% every half second")));
        ALL.add(new Def("endurance", "&6&lEndurance", "COOKED_BEEF",
                "movement", "Hunger drains slower.", 4000,
                v(10, 20, 30, 40, 50), AMP00000, NO_EFFECT,
                s("10% chance to keep hunger",
                        "20% chance to keep hunger",
                        "30% chance to keep hunger",
                        "40% chance to keep hunger",
                        "50% chance to keep hunger")));
        ALL.add(new Def("elytra_guard", "&d&lElytra Guard", "ELYTRA",
                "movement", "Your elytra wears slower.", 6000,
                v(20, 40, 60, 80, 100), AMP00000, NO_EFFECT,
                s("20% chance of no elytra wear",
                        "40% chance of no elytra wear",
                        "60% chance of no elytra wear",
                        "80% chance of no elytra wear",
                        "Elytra never wears out")));
        // ---- Survival ----
        ALL.add(new Def("night_eyes", "&b&lNight Eyes", "ENDER_EYE",
                "survival", "See in the dark. Hostiles glow.",
                3000, v(8, 12, 16, 20, 24), AMP00000,
                s("NIGHT_VISION:0", "NIGHT_VISION:0", "NIGHT_VISION:0",
                        "NIGHT_VISION:0", "NIGHT_VISION:0"),
                s("Hostiles glow within 8 blocks",
                        "Hostiles glow within 12 blocks",
                        "Hostiles glow within 16 blocks",
                        "Hostiles glow within 20 blocks",
                        "Hostiles glow within 24 blocks")));
        ALL.add(new Def("regeneration", "&d&lRegeneration", "GOLDEN_APPLE",
                "survival", "Slowly heal, always on.",
                9000, v(1, 2, 3, 4, 5), AMP00000, NO_EFFECT,
                s("Heal 1 heart every minute",
                        "Heal 2 hearts every minute",
                        "Heal 3 hearts every minute",
                        "Heal 4 hearts every minute",
                        "Heal 5 hearts every minute")));
        ALL.add(new Def("water_breathing", "&b&lWater Breathing",
                "TROPICAL_FISH", "survival",
                "Breathe underwater, always on.", 3000,
                v(10, 20, 30, 40, 50), AMP00000,
                s("WATER_BREATHING:0", "WATER_BREATHING:0",
                        "WATER_BREATHING:0", "WATER_BREATHING:0",
                        "WATER_BREATHING:0"),
                s("10% less damage underwater",
                        "20% less damage underwater",
                        "30% less damage underwater",
                        "40% less damage underwater",
                        "50% less damage underwater")));
        ALL.add(new Def("fire_resistance", "&6&lFire Resistance",
                "MAGMA_CREAM", "survival",
                "Fire and lava cannot hurt you.",
                6000, v(20, 40, 60, 80, 100), AMP00000,
                s("FIRE_RESISTANCE:0", "FIRE_RESISTANCE:0",
                        "FIRE_RESISTANCE:0", "FIRE_RESISTANCE:0",
                        "FIRE_RESISTANCE:0"),
                s("20% of mob meat drops cooked",
                        "40% of mob meat drops cooked",
                        "60% of mob meat drops cooked",
                        "80% of mob meat drops cooked",
                        "All mob meat drops cooked")));
        ALL.add(new Def("keeper", "&d&lKeeper", "ENCHANTED_BOOK",
                "survival", "Death takes less from you.", 6000,
                v(50, 75, 100, 100, 100), AMP00000, NO_EFFECT,
                s("Keep 50% XP on death",
                        "Keep 75% XP on death",
                        "Keep 100% XP on death",
                        "Keep hotbar + 100% XP on death",
                        "Keep inventory + 100% XP")));
        ALL.add(new Def("antidote", "&a&lAntidote", "MILK_BUCKET",
                "survival", "Poison and wither bite less.", 5000,
                v(20, 40, 60, 80, 100), AMP00000, NO_EFFECT,
                s("20% less poison/wither damage",
                        "40% less poison/wither damage",
                        "60% less poison/wither damage",
                        "80% less poison/wither damage",
                        "No poison or wither damage")));
        // ---- Economy ----
        ALL.add(new Def("haste", "&e&lHaste", "GOLDEN_PICKAXE", "economy",
                "Mine faster, always on.", 6000,
                NO_VALUES, a(0, 1, 2, 3, 4),
                s("FAST_DIGGING:0,HASTE:0", "FAST_DIGGING:1,HASTE:1",
                        "FAST_DIGGING:2,HASTE:2", "FAST_DIGGING:3,HASTE:3",
                        "FAST_DIGGING:4,HASTE:4"),
                s("Haste I", "Haste II", "Haste III", "Haste IV",
                        "Haste V")));
        ALL.add(new Def("fortune_soul", "&6&lLoot Luck", "GOLDEN_CARROT",
                "economy",
                "Luckier loot and fishing.",
                7000, NO_VALUES, a(0, 1, 2, 3, 4),
                s("LUCK:0", "LUCK:1", "LUCK:2", "LUCK:3", "LUCK:4"),
                s("Luck I", "Luck II", "Luck III", "Luck IV",
                        "Luck V")));
        ALL.add(new Def("xp_boost", "&a&lXP Boost", "EXPERIENCE_BOTTLE",
                "economy", "More experience from everything.", 8000,
                v(10, 25, 50, 65, 80), AMP00000, NO_EFFECT,
                s("+10% XP, bottles excluded", "+25% XP, bottles excluded", "+50% XP, bottles excluded",
                        "+65% XP, bottles excluded", "+80% XP, bottles excluded")));
        ALL.add(new Def("coin_boost", "&6&lCoin Boost", "GOLD_INGOT",
                "economy",
                "More Coins from Lotus income.", 10000,
                v(10, 25, 50, 60, 75), AMP00000, NO_EFFECT,
                s("+10% Lotus income Coins",
                        "+25% Lotus income Coins",
                        "+50% Lotus income Coins",
                        "+60% Lotus income Coins",
                        "+75% Lotus income Coins")));
        ALL.add(new Def("shop_discount", "&b&lShop Discount", "LODESTONE",
                "economy",
                "Shop prices drop. Cap 20% total.",
                5000, v(1, 2, 3, 4, 5), AMP00000, NO_EFFECT,
                s("+1% shop discount",
                        "+2% shop discount",
                        "+3% shop discount",
                        "+4% shop discount",
                        "+5% shop discount")));
        ALL.add(new Def("durability_soul", "&f&lDurability Soul", "ANVIL",
                "economy", "Gear wears slower, not elytra.", 8000,
                v(10, 20, 30, 40, 50), AMP00000, NO_EFFECT,
                s("10% chance gear takes no wear",
                        "20% chance gear takes no wear",
                        "30% chance gear takes no wear",
                        "40% chance gear takes no wear",
                        "50% chance gear takes no wear")));
    }

    public static Def byId(String id) {
        if (id == null) return null;
        for (Def d : ALL) if (d.id.equals(id)) return d;
        return null;
    }

    public static boolean isCategory(String category) {
        if (category == null) return false;
        for (String c : CATEGORIES) if (c.equals(category)) return true;
        return false;
    }

    public static String categoryName(String category) {
        if ("combat".equals(category)) return "&c&lCombat";
        if ("movement".equals(category)) return "&b&lMovement";
        if ("survival".equals(category)) return "&a&lSurvival";
        if ("economy".equals(category)) return "&6&lEconomy";
        return "&f&l" + category;
    }

    /** Category tab icons, distinct from every perk icon in the grid. */
    public static String categoryIcon(String category) {
        if ("combat".equals(category)) return "NETHERITE_SWORD";
        if ("movement".equals(category)) return "SUGAR";
        if ("survival".equals(category)) return "CAMPFIRE";
        if ("economy".equals(category)) return "EMERALD";
        return "PAPER";
    }

    /** Exact sum of one tier's prices across all default perks. */
    public static long tierSum(int tier) {
        long sum = 0L;
        for (Def d : ALL) {
            if (tier >= 1 && tier <= d.prices.length) {
                sum += d.prices[tier - 1];
            }
        }
        return sum;
    }

    /** Exact sum of all tier prices of all default perks: 9,156,000. */
    public static long totalSink() {
        long sum = 0L;
        for (Def d : ALL) sum += PerkMath.totalCost(d.prices);
        return sum;
    }
}
