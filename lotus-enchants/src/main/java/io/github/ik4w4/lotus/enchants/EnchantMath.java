package io.github.ik4w4.lotus.enchants;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure enchant math: prices, refunds, material classification, the
 * PDC storage format and effect formulas. No Bukkit types, so the
 * logic test can pin every number without a server.
 *
 * Price of buying tier t (1-based, sequential - you buy I, then II):
 *   coins = round(rarityBaseCoins * triangular(t) * costMultiplier)
 *   xpLevels = rarityBaseXpLevels * t
 * triangular(t) = t*(t+1)/2  ->  1, 3, 6, 10, 15.
 * The caller scales coins by the Core difficulty shopPrice
 * multiplier; XP levels are never difficulty-scaled.
 *
 * Remove refund = refundPercent of the summed Coin price of tiers
 * 1..t at today's config/difficulty (the item stores tiers, not
 * receipts). The XP refund is paid in XP POINTS, never levels:
 * refunding levels at a high current level would pay back far more
 * XP points than the levels cost when bought low (XP amplifier).
 * It is capped at refundPercent of the minimum XP points those
 * tier costs could have cost (each tier bought dropping to level
 * 0), so buy -> remove can never profit at any current level.
 * refundPercent is validated to 0..90 (the suite arbitrage rule).
 */
public final class EnchantMath {
    private EnchantMath() { }

    public static int triangular(int tier) {
        return tier <= 0 ? 0 : tier * (tier + 1) / 2;
    }

    /** Base (normal-difficulty) Coin price of buying {@code tier}. */
    public static long coinCost(long rarityBaseCoins, int tier,
                                double costMultiplier) {
        if (rarityBaseCoins <= 0 || tier <= 0) return 0;
        double mult = (Double.isNaN(costMultiplier)
                || Double.isInfinite(costMultiplier) || costMultiplier < 0)
                ? 1.0 : costMultiplier;
        double raw = rarityBaseCoins * (double) triangular(tier) * mult;
        if (raw >= 9.0e18) return Long.MAX_VALUE;
        return Math.max(0L, Math.round(raw));
    }

    /** Vanilla XP levels charged for buying {@code tier}. */
    public static int xpLevelCost(int rarityBaseXpLevels, int tier) {
        if (rarityBaseXpLevels <= 0 || tier <= 0) return 0;
        long raw = (long) rarityBaseXpLevels * tier;
        return raw > 100000 ? 100000 : (int) raw;
    }

    /** Summed base Coin price of tiers 1..tier (refund basis). */
    public static long totalCoinCost(long rarityBaseCoins, int tier,
                                     double costMultiplier) {
        long sum = 0;
        for (int t = 1; t <= tier; t++) {
            long c = coinCost(rarityBaseCoins, t, costMultiplier);
            sum = (Long.MAX_VALUE - sum < c) ? Long.MAX_VALUE : sum + c;
        }
        return sum;
    }

    public static int totalXpLevelCost(int rarityBaseXpLevels, int tier) {
        int sum = 0;
        for (int t = 1; t <= tier; t++) sum += xpLevelCost(rarityBaseXpLevels, t);
        return sum;
    }

    /** Partial refund: floor(amount * percent / 100), percent 0..90. */
    public static long refund(long amount, double percent) {
        if (amount <= 0) return 0;
        double p = EnchantsValidate.clampDouble(percent, 0, 90, 50);
        return (long) Math.floor(amount * p / 100.0);
    }

    // ---- Material classification (by name, tier-proof) ----

    public static boolean isWeapon(String material) {
        return material != null && (material.endsWith("_SWORD")
                || material.endsWith("_AXE")
                || material.endsWith("_SPEAR")
                || material.equals("TRIDENT")
                || material.equals("MACE"));
    }

    public static boolean isTool(String material) {
        return material != null && (material.endsWith("_PICKAXE")
                || material.endsWith("_SHOVEL") || material.endsWith("_AXE"));
    }

    public static boolean isHoe(String material) {
        return material != null && material.endsWith("_HOE");
    }

    public static boolean isArmor(String material) {
        return material != null && (material.endsWith("_HELMET")
                || material.endsWith("_CHESTPLATE")
                || material.endsWith("_LEGGINGS")
                || material.endsWith("_BOOTS")
                || material.equals("ELYTRA")
                || material.equals("TURTLE_HELMET"));
    }

    public static boolean isBoots(String material) {
        return material != null && material.endsWith("_BOOTS");
    }

    /**
     * Materials Fortune Soul / Looting+ may never clone: containers
     * whose item form carries contents (a filled shulker box mined
     * with Fortune Soul would duplicate everything inside it).
     * The listener additionally refuses any stack with PDC tags
     * (shop-bought, crate keys, Lotus-enchanted gear).
     */
    public static boolean duplicableDropMaterial(String material) {
        return material != null && !material.endsWith("SHULKER_BOX")
                && !material.equals("BUNDLE")
                && !material.endsWith("_BUNDLE");
    }

    /** True when at least one catalogue enchant applies to the material. */
    public static boolean hasApplicableEnchant(String material) {
        if (material == null) return false;
        for (EnchantDef def : EnchantDef.values()) {
            if (appliesTo(def, material)) return true;
        }
        return false;
    }

    public static boolean appliesTo(EnchantDef def, String material) {
        if (def == null || material == null) return false;
        switch (def.applies) {
            case WEAPON: return isWeapon(material);
            case TOOL: return isTool(material);
            case HOE: return isHoe(material);
            case WEAPON_TOOL:
                return isWeapon(material) || isTool(material)
                        || isHoe(material);
            case ARMOR: return isArmor(material);
            case BOOTS: return isBoots(material);
            default: return false;
        }
    }

    // ---- PDC storage format: "lifesteal:3,critical:2" ----

    public static String serialize(Map<EnchantDef, Integer> enchants) {
        if (enchants == null || enchants.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        // Catalogue order, so lore and storage are stable.
        for (EnchantDef def : EnchantDef.values()) {
            Integer tier = enchants.get(def);
            if (tier == null || tier.intValue() <= 0) continue;
            if (out.length() > 0) out.append(',');
            out.append(def.id).append(':')
               .append(Math.min(tier.intValue(), def.maxTier));
        }
        return out.toString();
    }

    /**
     * Parse the PDC string. Unknown ids, malformed pairs and tiers
     * outside 1..maxTier are dropped/clamped - a hand-edited or
     * future-version item can never crash or over-tier an enchant.
     */
    public static Map<EnchantDef, Integer> parse(String text) {
        Map<EnchantDef, Integer> out =
                new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        if (text == null || text.trim().isEmpty()) return out;
        for (String pair : text.split(",")) {
            String[] parts = pair.trim().split(":");
            if (parts.length != 2) continue;
            EnchantDef def = EnchantDef.byId(parts[0].trim());
            if (def == null) continue;
            int tier;
            try {
                tier = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (tier <= 0) continue;
            tier = Math.min(tier, def.maxTier);
            Integer old = out.get(def);
            if (old == null || tier > old.intValue()) out.put(def, tier);
        }
        return out;
    }

    /**
     * Anvil merge of two enchant sets onto one item: higher tier wins
     * per enchant. FULL OR CANCEL: returns the merged set only when
     * every enchant in {@code add} survives in it at at least its
     * add tier; a conflicting or over-limit enchant would be eaten
     * by a partial merge, so the whole merge returns null and the
     * caller refuses the anvil result (no item loss). Identical or
     * lower-tier add sets are already present at a higher tier and
     * merge to the base set.
     */
    /** Normal (non-ultimate) enchants on an item. */
    public static int normalCount(Map<EnchantDef, Integer> have) {
        int n = 0;
        if (have != null) for (EnchantDef d : have.keySet())
            if (!d.isUltimate()) n++;
        return n;
    }
    /** Ultimate enchants on an item (rule: at most 1, always). */
    public static int ultimateCount(Map<EnchantDef, Integer> have) {
        int n = 0;
        if (have != null) for (EnchantDef d : have.keySet())
            if (d.isUltimate()) n++;
        return n;
    }
    /**
     * SkyBlock slot rule: the normal cap counts NORMAL enchants
     * only; the one ultimate slot is separate and always
     * available regardless of normal count (conflicts still
     * apply: one ultimate total, One For All exclusive).
     */
    public static boolean slotFull(Map<EnchantDef, Integer> have,
                                   EnchantDef def, int maxNormal) {
        if (have == null || def == null || have.containsKey(def))
            return false;
        if (def.isUltimate()) return ultimateCount(have) >= 1;
        return maxNormal > 0 && normalCount(have) >= maxNormal;
    }

    public static Map<EnchantDef, Integer> merge(
            Map<EnchantDef, Integer> base, Map<EnchantDef, Integer> add,
            int maxPerItem) {
        Map<EnchantDef, Integer> out =
                new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        if (base != null) out.putAll(base);
        if (add == null || add.isEmpty()) return out;
        for (Map.Entry<EnchantDef, Integer> e : add.entrySet()) {
            EnchantDef def = e.getKey();
            int tier = Math.min(e.getValue().intValue(), def.maxTier);
            Integer current = out.get(def);
            if (current != null && current.intValue() >= tier) continue;
            if (current == null) {
                if (slotFull(out, def, maxPerItem)) continue;
                boolean conflict = false;
                for (EnchantDef have : out.keySet()) {
                    if (def.conflictsWith(have)) { conflict = true; break; }
                }
                if (conflict) continue;
            }
            out.put(def, tier);
        }
        // Full-or-cancel: every add enchant must survive at >= its
        // add tier, changed or not. One skipped conflict / over-
        // limit enchant refuses the whole merge.
        for (Map.Entry<EnchantDef, Integer> e : add.entrySet()) {
            Integer cur = out.get(e.getKey());
            int want = Math.min(e.getValue().intValue(),
                    e.getKey().maxTier);
            if (cur == null || cur.intValue() < want) return null;
        }
        return out;
    }

    /** First conflicting enchant already on the item, or null. */
    public static EnchantDef conflictIn(Map<EnchantDef, Integer> have,
                                        EnchantDef def) {
        if (have == null || def == null) return null;
        for (EnchantDef other : have.keySet()) {
            if (other != def && def.conflictsWith(other)) return other;
        }
        return null;
    }

    // ---- Effect formulas (strength = config per-tier value) ----

    /** Lifesteal heal: % of damage dealt, never above the cap. */
    public static double lifestealHeal(double damage, int tier,
                                       double strengthPercent, double cap) {
        if (damage <= 0 || tier <= 0) return 0;
        return Math.min(Math.max(0, cap),
                damage * strengthPercent * tier / 100.0);
    }

    /** Execute bonus %: strength*tier at 0 HP, 0 at full HP. */
    public static double executeBonusPercent(double healthFraction,
                                             int tier, double strength) {
        double missing = 1.0 - clamp01(healthFraction);
        return Math.max(0, strength) * tier * missing;
    }

    /**
     * Giant Killer bonus %: strength*tier per 1% the target's max
     * health exceeds the attacker's, capped at capPercent.
     */
    public static double giantKillerBonusPercent(double attackerMax,
            double targetMax, int tier, double strength, double capPercent) {
        if (attackerMax <= 0 || targetMax <= attackerMax || tier <= 0) return 0;
        double excessPercent = (targetMax - attackerMax) / attackerMax * 100.0;
        return Math.min(Math.max(0, capPercent),
                excessPercent * Math.max(0, strength) * tier);
    }

    /** Combo bonus % for a stack count (stacks already capped). */
    public static double comboBonusPercent(int stacks, int tier,
                                           double strength) {
        if (stacks <= 0 || tier <= 0) return 0;
        return stacks * Math.max(0, strength) * tier;
    }

    /** Soul Eater charged bonus damage, capped. */
    public static double soulEaterBonus(double victimMaxHealth, int tier,
                                        double strengthPercent, double cap) {
        if (victimMaxHealth <= 0 || tier <= 0) return 0;
        return Math.min(Math.max(0, cap),
                victimMaxHealth * strengthPercent * tier / 100.0);
    }

    /** Chimera bonus %: strength*tier per other enchant, capped. */
    public static double chimeraBonusPercent(int otherEnchants, int tier,
            double strength, double capPercent) {
        if (otherEnchants <= 0 || tier <= 0) return 0;
        return Math.min(Math.max(0, capPercent),
                otherEnchants * Math.max(0, strength) * tier);
    }

    /** Swarm bonus %: strength*tier per nearby mob, count capped. */
    public static double swarmBonusPercent(int nearbyMobs, int tier,
            double strength, int maxMobs, double capPercent) {
        if (nearbyMobs <= 0 || tier <= 0) return 0;
        int counted = Math.min(nearbyMobs, Math.max(0, maxMobs));
        return Math.min(Math.max(0, capPercent),
                counted * Math.max(0, strength) * tier);
    }

    /** Legion bonus %: strength per total tier per nearby player. */
    public static double legionBonusPercent(int nearbyPlayers,
            int totalTiers, double strength, int maxPlayers,
            double capPercent) {
        if (nearbyPlayers <= 0 || totalTiers <= 0) return 0;
        int counted = Math.min(nearbyPlayers, Math.max(0, maxPlayers));
        return Math.min(Math.max(0, capPercent),
                counted * Math.max(0, strength) * totalTiers);
    }

    /** Last Stand reduction % at/below the health threshold. */
    public static double lastStandReductionPercent(double healthFraction,
            int totalTiers, double strength, double thresholdPercent,
            double capPercent) {
        if (totalTiers <= 0) return 0;
        if (clamp01(healthFraction) * 100.0
                > Math.max(0, thresholdPercent)) {
            return 0;
        }
        return Math.min(Math.max(0, capPercent),
                totalTiers * Math.max(0, strength));
    }

    /** Fatal Tempo attack-speed bonus % for a stack count. */
    public static double fatalTempoBonusPercent(int stacks, int tier,
            double strength, int maxStacks) {
        if (stacks <= 0 || tier <= 0) return 0;
        int counted = Math.min(stacks, Math.max(0, maxStacks));
        return counted * Math.max(0, strength) * tier;
    }

    /** One For All bonus %: strength*tier, nothing else on item. */
    public static double oneForAllBonusPercent(int tier, double strength) {
        return tier <= 0 ? 0 : Math.max(0, strength) * tier;
    }

    /** Protection+ total reduction %, summed over pieces, capped. */
    public static double protectionReductionPercent(int totalTiers,
            double strength, double capPercent) {
        if (totalTiers <= 0) return 0;
        return Math.min(Math.max(0, capPercent),
                totalTiers * Math.max(0, strength));
    }

    /**
     * Hard ceiling on the Wisdom total XP bonus %: config
     * effects.wisdom-cap-percent is clamped to at most this, and the
     * formula clamps again, so no config value can pass +100% (2x).
     */
    public static final double WISDOM_CAP_MAX_PERCENT = 100.0;

    /** Wisdom total XP bonus %, summed over pieces, hard-capped. */
    public static double wisdomBonusPercent(int totalTiers,
            double strength, double capPercent) {
        double cap = Math.min(WISDOM_CAP_MAX_PERCENT,
                Math.max(0, capPercent));
        return protectionReductionPercent(totalTiers, strength, cap);
    }

    /**
     * Hard ceiling on the final vanilla XP amount of one event
     * after Experience (kill/block drop) or Wisdom (ExpChange)
     * applies its bonus. Bounds a single very large orb/event; normal
     * play never reaches it.
     */
    public static final int MAX_XP_PER_EVENT = 20000;

    /**
     * XP amount after a bonus %: round(base * (1 + bonus/100)),
     * floored at 0 and capped at {@link #MAX_XP_PER_EVENT}.
     * Overflow-safe for hostile base/bonus values.
     */
    public static int cappedXpAmount(int baseAmount, double bonusPercent) {
        if (baseAmount <= 0) return 0;
        double bonus = (Double.isNaN(bonusPercent)
                || Double.isInfinite(bonusPercent))
                ? 0 : Math.max(0, bonusPercent);
        double scaled = baseAmount * (1.0 + bonus / 100.0);
        if (scaled >= MAX_XP_PER_EVENT) return MAX_XP_PER_EVENT;
        return Math.max(0, (int) Math.round(scaled));
    }

    /**
     * Total vanilla XP points needed to reach {@code level} from 0.
     * Exact integer form of the vanilla curve:
     *   level <= 16: L^2 + 6L
     *   level <= 31: (5L^2 - 81L + 720) / 2
     *   else:        (9L^2 - 325L + 4440) / 2
     */
    public static long totalXpPointsForLevel(int level) {
        if (level <= 0) return 0L;
        long l = level;
        if (level <= 16) return l * l + 6L * l;
        if (level <= 31) return (5L * l * l - 81L * l + 720L) / 2L;
        return (9L * l * l - 325L * l + 4440L) / 2L;
    }

    /**
     * Minimum XP points buying tiers 1..tier could have cost: each
     * tier bought at exactly its level cost, dropping to level 0,
     * costs totalXpPointsForLevel(cost) points. Buying from any
     * higher level (or with progress into a level) costs at least
     * as many points, because the vanilla curve's marginal cost
     * only rises. This is the exact cap basis for the XP refund.
     */
    public static long minimumXpPointsSpent(int rarityBaseXpLevels,
                                            int tier) {
        long sum = 0L;
        for (int t = 1; t <= tier; t++) {
            long points = totalXpPointsForLevel(
                    xpLevelCost(rarityBaseXpLevels, t));
            sum = (Long.MAX_VALUE - sum < points)
                    ? Long.MAX_VALUE : sum + points;
        }
        return sum;
    }

    /**
     * XP POINTS refunded on removal: refundPercent (0..90) of the
     * minimum points spent, floored. Independent of the player's
     * current level, so removing at level 500 pays the same points
     * as removing at level 0 - no XP amplifier. Capped at
     * Integer.MAX_VALUE for Player.giveExp.
     */
    public static long xpPointRefund(int rarityBaseXpLevels, int tier,
                                     double refundPercent) {
        long points = refund(
                minimumXpPointsSpent(rarityBaseXpLevels, tier),
                refundPercent);
        return Math.min(Integer.MAX_VALUE, points);
    }

    /** Level after paying an XP-level cost, floored at 0. */
    public static int levelAfterXpCost(int currentLevel, int cost) {
        long next = (long) currentLevel - Math.max(0, cost);
        return next <= 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, next);
    }

    /** Thorns+ total reflect %, summed over pieces, capped. */
    public static double thornsReflectPercent(int totalTiers,
            double strength, double capPercent) {
        if (totalTiers <= 0) return 0;
        return Math.min(Math.max(0, capPercent),
                totalTiers * Math.max(0, strength));
    }

    /** Thorns+ reflected damage from a melee hit's final damage. */
    public static double thornsReflectDamage(double finalDamage,
            int totalTiers, double strength, double capPercent) {
        if (finalDamage <= 0 || totalTiers <= 0) return 0;
        return finalDamage * thornsReflectPercent(totalTiers, strength,
                capPercent) / 100.0;
    }

    /**
     * Hard cap on TOTAL fall-damage reduction from Lotus sources
     * (Feather Falling+ enchant + LotusSkills Building buff +
     * LotusShop Fall Guard perk, combined multiplicatively).
     * No combination may pass 75%: fall damage is never fully
     * negated by Lotus (the Fall Guard III 100% immunity bug).
     * Vanilla Feather Falling / Resistance are already inside the
     * damage the server hands us, so the cap applies to the Lotus
     * reductions stacked on top of vanilla.
     */
    public static final double FALL_REDUCTION_CAP_PERCENT = 75.0;

    /** Feather Falling+ contribution: strength % per tier, capped. */
    public static double featherFallingPercent(int tier, double strength) {
        if (tier <= 0) return 0;
        return Math.min(FALL_REDUCTION_CAP_PERCENT,
                tier * Math.max(0, strength));
    }

    /**
     * Combined fall reduction % of the three Lotus sources,
     * multiplicative (each cuts what the previous left), then
     * hard-capped at {@link #FALL_REDUCTION_CAP_PERCENT} (or a lower
     * configured cap; a cap above 75 is clamped back to 75).
     */
    public static double combinedFallReductionPercent(double featherPercent,
            double buildingBuffPercent, double fallGuardPercent,
            double capPercent) {
        double cap = Math.min(FALL_REDUCTION_CAP_PERCENT,
                Math.max(0, capPercent));
        double remaining = (1.0 - clampPercent(featherPercent) / 100.0)
                * (1.0 - clampPercent(buildingBuffPercent) / 100.0)
                * (1.0 - clampPercent(fallGuardPercent) / 100.0);
        double combined = (1.0 - remaining) * 100.0;
        return Math.min(cap, Math.max(0, combined));
    }

    public static double combinedFallReductionPercent(double featherPercent,
            double buildingBuffPercent, double fallGuardPercent) {
        return combinedFallReductionPercent(featherPercent,
                buildingBuffPercent, fallGuardPercent,
                FALL_REDUCTION_CAP_PERCENT);
    }

    /** Fall damage after the capped combined reduction. */
    public static double fallDamageAfter(double originalDamage,
            double featherPercent, double buildingBuffPercent,
            double fallGuardPercent, double capPercent) {
        if (originalDamage <= 0) return 0;
        double reduction = combinedFallReductionPercent(featherPercent,
                buildingBuffPercent, fallGuardPercent, capPercent);
        return originalDamage * (1.0 - reduction / 100.0);
    }

    /** Minimum fall damage that must survive: (100-cap)% of original. */
    public static double fallDamageFloor(double originalDamage,
                                         double capPercent) {
        if (originalDamage <= 0) return 0;
        double cap = Math.min(FALL_REDUCTION_CAP_PERCENT,
                Math.max(0, capPercent));
        return originalDamage * (1.0 - cap / 100.0);
    }

    /** Hard cap on TOTAL non-fall Lotus damage reduction %. */
    public static final double DAMAGE_REDUCTION_CAP_PERCENT = 75.0;

    /**
     * Combined non-fall reduction % of any number of Lotus sources,
     * multiplicative, hard-capped at the configured cap (itself
     * clamped to at most 75). Protection+ 60% + Last Stand 40%
     * combines to 76% uncapped; this returns exactly 75 at default.
     */
    public static double combinedDamageReductionPercent(
            double capPercent, double... percents) {
        double cap = Math.min(DAMAGE_REDUCTION_CAP_PERCENT,
                Math.max(0, capPercent));
        if (Double.isNaN(cap)) cap = DAMAGE_REDUCTION_CAP_PERCENT;
        return Math.min(cap, combinedReductionPercent(percents));
    }

    /** Combined multiplicative reduction % of sources, uncapped. */
    public static double combinedReductionPercent(double... percents) {
        double remaining = 1.0;
        if (percents != null) {
            for (double pct : percents) {
                remaining *= 1.0 - clampPercent(pct) / 100.0;
            }
        }
        return Math.max(0, (1.0 - remaining) * 100.0);
    }

    /**
     * Minimum non-fall damage that must survive Lotus reductions:
     * (100-cap)% of the pre-Lotus (post-vanilla, pre-absorption)
     * damage. Cap clamped to at most 75, like the fall floor.
     */
    public static double damageFloor(double originalDamage,
                                     double capPercent) {
        if (!(originalDamage > 0)) return 0;
        double cap = Math.min(DAMAGE_REDUCTION_CAP_PERCENT,
                Math.max(0, capPercent));
        if (Double.isNaN(cap)) cap = DAMAGE_REDUCTION_CAP_PERCENT;
        return originalDamage * (1.0 - cap / 100.0);
    }

    private static double clampPercent(double pct) {
        if (Double.isNaN(pct)) return 0;
        return Math.max(0, Math.min(100, pct));
    }

    /**
     * Depth Strider+ smooth per-tick factor (2026-12-31 water-lag
     * fix): the old armor tick multiplied horizontal velocity by
     * 1 + strength*tier/100 once a second - at strength 6.0 that
     * is +6% (I) to +30% (V) in ONE setVelocity burst, a visible
     * surge/rubber-band at ~100ms ping, stacked on Swim Soul.
     * The 20th root every tick compounds to the exact same factor
     * per second (perTick^20 == 1 + strength*tier/100): tier V is
     * +1.32%/tick instead of +30% once a second.
     */
    public static double depthStriderFactorPerTick(
            double strength, int tier) {
        if (tier <= 0 || Double.isNaN(strength) || strength <= 0) {
            return 1.0;
        }
        return Math.pow(1.0 + strength * tier / 100.0, 1.0 / 20.0);
    }

    /** Sugar Rush speed amplifier: tier 1-2 -> I, 3-4 -> II, 5 -> III. */
    public static int sugarRushAmplifier(int tier) {
        if (tier <= 0) return -1;
        return Math.min(2, (tier - 1) / 2);
    }

    public static double clamp01(double v) {
        if (Double.isNaN(v)) return 1.0;
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static final String[] ROMAN =
            {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

    public static String roman(int tier) {
        if (tier <= 0) return "";
        return tier < ROMAN.length ? ROMAN[tier] : String.valueOf(tier);
    }

    // ---- Item lore (SkyBlock-style block) ----

    /**
     * Exact effect value at a tier: strength*tier, except Sugar
     * Rush (Speed level), Feather Falling+ (its hard cap) and the
     * single-tier enchants. Shared by the GUI cards and item lore
     * stats so both always show the same number.
     */
    public static double effectValue(EnchantDef def, int tier,
                                     double strength) {
        if (tier <= 0) return 0;
        switch (def) {
            case SUGAR_RUSH:
                return sugarRushAmplifier(tier) + 1;
            case FEATHER_FALLING_PLUS:
                return featherFallingPercent(tier, strength);
            case REPLENISH:
                return tier;
            default:
                return strength * tier;
        }
    }

    /** Trim a lore/GUI number: 50.0 -> "50", 12.50 -> "12.5". */
    public static String trimNumber(double v) {
        if (v == Math.floor(v)) return String.valueOf((long) v);
        String text = String.format(Locale.ROOT, "%.2f", v);
        while (text.endsWith("0")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.endsWith(".")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    /** Enchants in catalogue order, grouped two per lore line. */
    public static List<List<Map.Entry<EnchantDef, Integer>>> groupedPairs(
            Map<EnchantDef, Integer> enchants) {
        List<Map.Entry<EnchantDef, Integer>> flat =
                new ArrayList<Map.Entry<EnchantDef, Integer>>(
                        ordered(enchants).entrySet());
        List<List<Map.Entry<EnchantDef, Integer>>> pairs =
                new ArrayList<List<Map.Entry<EnchantDef, Integer>>>();
        for (int i = 0; i < flat.size(); i += 2) {
            pairs.add(flat.subList(i, Math.min(flat.size(), i + 2)));
        }
        return pairs;
    }

    /** Highest rarity present, or null for an empty set. */
    public static EnchantDef.Rarity highestRarity(
            Map<EnchantDef, Integer> enchants) {
        EnchantDef.Rarity best = null;
        if (enchants != null) {
            for (EnchantDef def : enchants.keySet()) {
                if (best == null || def.rarity.ordinal() > best.ordinal()) {
                    best = def.rarity;
                }
            }
        }
        return best;
    }

    /** Footer gear type from a material name: SWORD, BOOTS, BOOK... */
    public static String gearTypeName(String material) {
        if (material == null) return "GEAR";
        if (material.equals("ENCHANTED_BOOK")) return "BOOK";
        if (material.equals("ELYTRA")) return "ELYTRA";
        if (material.equals("TURTLE_HELMET")) return "HELMET";
        int cut = material.lastIndexOf('_');
        String suffix = cut >= 0 ? material.substring(cut + 1) : material;
        if (suffix.equals("SWORD") || suffix.equals("AXE")
                || suffix.equals("PICKAXE") || suffix.equals("SHOVEL")
                || suffix.equals("HOE") || suffix.equals("HELMET")
                || suffix.equals("CHESTPLATE") || suffix.equals("LEGGINGS")
                || suffix.equals("BOOTS")) {
            return suffix;
        }
        if (material.equals("TRIDENT")) return "TRIDENT";
        if (material.equals("MACE")) return "MACE";
        if (suffix.equals("SPEAR")) return suffix;
        return "GEAR";
    }

    // ---- Removed enchants (join migration, refund basis) ----

    /**
     * Enchants removed from the catalogue. Telekinesis (LotusSkills
     * Level 6 unlock) and Magnet (LotusSkills total-skill radius) are
     * owned by LotusSkills alone; Bank duplicated the LotusShop
     * Keeper perk's death-XP retention and was replaced by Thorns+.
     * This table exists only so the join migration can find these ids
     * in old item PDC and refund the full summed tier Coin cost at
     * the rarity they were sold at. Nothing can buy or apply them.
     */
    public enum RemovedEnchant {
        TELEKINESIS("telekinesis", "Telekinesis",
                EnchantDef.Rarity.UNCOMMON, 1),
        MAGNET("magnet", "Magnet", EnchantDef.Rarity.UNCOMMON, 5),
        BANK("bank", "Bank", EnchantDef.Rarity.LEGENDARY, 5);

        public final String id;
        public final String display;
        public final EnchantDef.Rarity rarity;
        public final int maxTier;

        RemovedEnchant(String id, String display,
                       EnchantDef.Rarity rarity, int maxTier) {
            this.id = id; this.display = display;
            this.rarity = rarity; this.maxTier = maxTier;
        }

        /** Match a PDC id part, separators/case ignored like parse(). */
        public static RemovedEnchant byId(String text) {
            if (text == null) return null;
            String key = EnchantDef.normalize(text);
            for (RemovedEnchant r : values()) {
                if (EnchantDef.normalize(r.id).equals(key)
                        || EnchantDef.normalize(r.display).equals(key)
                        || EnchantDef.normalize(r.name()).equals(key)) {
                    return r;
                }
            }
            return null;
        }
    }

    /**
     * Removed enchants present in a PDC string, tiers clamped to the
     * old max tier, higher duplicate wins, malformed pairs dropped
     * (same hostile-input rules as {@link #parse}).
     */
    public static Map<RemovedEnchant, Integer> removedTiers(String text) {
        Map<RemovedEnchant, Integer> out =
                new EnumMap<RemovedEnchant, Integer>(RemovedEnchant.class);
        if (text == null || text.trim().isEmpty()) return out;
        for (String pair : text.split(",")) {
            String[] parts = pair.trim().split(":");
            if (parts.length != 2) continue;
            RemovedEnchant def = RemovedEnchant.byId(parts[0].trim());
            if (def == null) continue;
            int tier;
            try {
                tier = Integer.parseInt(parts[1].trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (tier <= 0) continue;
            tier = Math.min(tier, def.maxTier);
            Integer old = out.get(def);
            if (old == null || tier > old.intValue()) out.put(def, tier);
        }
        return out;
    }

    /**
     * The PDC string with every removed-enchant pair stripped.
     * Surviving pairs are kept verbatim, including ids this version
     * does not know (a future enchant is never deleted by migration).
     */
    public static String withoutRemoved(String text) {
        if (text == null || text.trim().isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String pair : text.split(",")) {
            String trimmed = pair.trim();
            if (trimmed.isEmpty()) continue;
            String idPart = trimmed.split(":")[0].trim();
            if (RemovedEnchant.byId(idPart) != null) continue;
            if (out.length() > 0) out.append(',');
            out.append(trimmed);
        }
        return out.toString();
    }

    /** a + b for non-negative Coin amounts, saturating at Long.MAX. */
    public static long saturatingAdd(long a, long b) {
        if (a <= 0) return Math.max(0, b);
        if (b <= 0) return a;
        return Long.MAX_VALUE - a < b ? Long.MAX_VALUE : a + b;
    }

    /** a * b for non-negative Coin amounts, saturating at Long.MAX. */
    public static long saturatingMultiply(long a, long b) {
        if (a <= 0 || b <= 0) return 0;
        return Long.MAX_VALUE / a < b ? Long.MAX_VALUE : a * b;
    }

    // ---- Join migration planner (removed / tier-clamped / ultimates) ----

    /** Rarity an enchant was sold at before the ultimate rewrite. */
    static EnchantDef.Rarity refundBasisRarity(EnchantDef def) {
        if (def == EnchantDef.WISDOM) return EnchantDef.Rarity.EPIC;
        if (def == EnchantDef.COMBO) return EnchantDef.Rarity.RARE;
        return def.rarity;
    }

    /** Max tier before the ultimate rewrite (Wisdom/Combo were I-V). */
    static int legacyMaxTier(EnchantDef def) {
        return (def == EnchantDef.WISDOM || def == EnchantDef.COMBO)
                ? 5 : def.maxTier;
    }

    /** One migration refund: tiers (toTier, fromTier] at basis rarity. */
    public static final class MigrationRefund {
        public final String id;
        public final String display;
        public final int fromTier;
        public final int toTier;
        public final EnchantDef.Rarity basisRarity;
        /** Summed base Coin cost of the refunded tiers (unscaled). */
        public final long baseCoins;

        MigrationRefund(String id, String display, int fromTier, int toTier,
                        EnchantDef.Rarity basisRarity, long baseCoins) {
            this.id = id; this.display = display;
            this.fromTier = fromTier; this.toTier = toTier;
            this.basisRarity = basisRarity; this.baseCoins = baseCoins;
        }
    }

    /** Migration outcome for one item's PDC string. */
    public static final class MigrationPlan {
        /** Enchants that stay, at their final tiers. */
        public final Map<EnchantDef, Integer> kept;
        /** Unknown future-id pairs, preserved verbatim (may be ""). */
        public final String unknownPairs;
        public final List<MigrationRefund> refunds;
        /** Summed base Coin refund before difficulty scaling. */
        public final long totalBaseRefund;
        public final boolean changed;

        MigrationPlan(Map<EnchantDef, Integer> kept, String unknownPairs,
                      List<MigrationRefund> refunds, long totalBaseRefund,
                      boolean changed) {
            this.kept = kept; this.unknownPairs = unknownPairs;
            this.refunds = refunds; this.totalBaseRefund = totalBaseRefund;
            this.changed = changed;
        }

        /** Final PDC string: kept enchants plus unknown pairs. */
        public String finalPdc() {
            String known = serialize(kept);
            if (unknownPairs == null || unknownPairs.isEmpty()) return known;
            return known.isEmpty() ? unknownPairs
                    : known + "," + unknownPairs;
        }
    }

    private static long tierRangeCost(long rarityBaseCoins, int fromTier,
                                      int toTier, double costMultiplier) {
        long sum = 0;
        for (int t = toTier + 1; t <= fromTier; t++) {
            sum = saturatingAdd(sum,
                    coinCost(rarityBaseCoins, t, costMultiplier));
        }
        return sum;
    }

    /**
     * Plan the join migration for one PDC string:
     *  - removed enchants (Telekinesis/Magnet/Bank) strip with a
     *    full summed-tier Coin refund at their old rarity;
     *  - Wisdom/Combo tiers above the new ultimate max III clamp
     *    to III, excess tiers refunded full at the old rarity
     *    (Epic/Rare - what was actually paid);
     *  - more than one ultimate on the item: the ultimate with the
     *    highest summed refund-basis value stays (ties: catalogue
     *    order), extras strip with a full refund at refund basis;
     *  - One For All kept: every other enchant strips, full refund;
     *  - unknown future ids are preserved verbatim, never refunded.
     * Refund amounts are base Coins; the caller difficulty-scales
     * the summed total once, exactly like a remove refund basis.
     */
    public static MigrationPlan planMigration(String text,
            Map<EnchantDef.Rarity, Long> baseCoins,
            Map<String, Double> costMultipliers) {
        return planMigration(text, baseCoins, costMultipliers, 8);
    }

    public static MigrationPlan planMigration(String text,
            Map<EnchantDef.Rarity, Long> baseCoins,
            Map<String, Double> costMultipliers, int maxNormal) {
        Map<EnchantDef, Integer> kept = parse(text);
        List<MigrationRefund> refunds = new ArrayList<MigrationRefund>();
        long total = 0;
        // Raw tiers (unclamped) for excess-tier refunds.
        Map<EnchantDef, Integer> raw =
                new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        StringBuilder unknown = new StringBuilder();
        if (text != null && !text.trim().isEmpty()) {
            for (String pair : text.split(",")) {
                String trimmed = pair.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split(":");
                EnchantDef def = parts.length == 2
                        ? EnchantDef.byId(parts[0].trim()) : null;
                if (def == null) {
                    if (RemovedEnchant.byId(
                            trimmed.split(":")[0].trim()) == null) {
                        if (unknown.length() > 0) unknown.append(',');
                        unknown.append(trimmed);
                    }
                    continue;
                }
                try {
                    int tier = Integer.parseInt(parts[1].trim());
                    if (tier > 0) {
                        tier = Math.min(tier, legacyMaxTier(def));
                        Integer old = raw.get(def);
                        if (old == null || tier > old.intValue()) {
                            raw.put(def, tier);
                        }
                    }
                } catch (NumberFormatException ignored) { }
            }
        }
        for (Map.Entry<RemovedEnchant, Integer> e
                : removedTiers(text).entrySet()) {
            RemovedEnchant removed = e.getKey();
            long base = tierRangeCost(baseFor(baseCoins, removed.rarity),
                    e.getValue().intValue(), 0,
                    multiplierFor(costMultipliers, removed.id));
            refunds.add(new MigrationRefund(removed.id, removed.display,
                    e.getValue().intValue(), 0, removed.rarity, base));
            total = saturatingAdd(total, base);
        }
        for (Map.Entry<EnchantDef, Integer> e : raw.entrySet()) {
            EnchantDef def = e.getKey();
            int rawTier = e.getValue().intValue();
            if (rawTier > def.maxTier) {
                long base = tierRangeCost(
                        baseFor(baseCoins, refundBasisRarity(def)),
                        rawTier, def.maxTier,
                        multiplierFor(costMultipliers, def.id));
                refunds.add(new MigrationRefund(def.id, def.display,
                        rawTier, def.maxTier, refundBasisRarity(def), base));
                total = saturatingAdd(total, base);
            }
        }
        // One ultimate per item: keep the most valuable, refund rest.
        List<EnchantDef> ultimates = new ArrayList<EnchantDef>();
        for (EnchantDef def : EnchantDef.values()) {
            if (def.isUltimate() && kept.containsKey(def)) {
                ultimates.add(def);
            }
        }
        if (ultimates.size() > 1) {
            EnchantDef keep = null;
            long keepValue = -1;
            for (EnchantDef def : ultimates) {
                long value = tierRangeCost(
                        baseFor(baseCoins, refundBasisRarity(def)),
                        kept.get(def).intValue(), 0,
                        multiplierFor(costMultipliers, def.id));
                if (value > keepValue) {
                    keepValue = value;
                    keep = def;
                }
            }
            for (EnchantDef def : ultimates) {
                if (def == keep) continue;
                int tier = kept.remove(def).intValue();
                long base = tierRangeCost(
                        baseFor(baseCoins, refundBasisRarity(def)),
                        tier, 0, multiplierFor(costMultipliers, def.id));
                refunds.add(new MigrationRefund(def.id, def.display,
                        tier, 0, refundBasisRarity(def), base));
                total = saturatingAdd(total, base);
            }
        }
        // One For All blocks every other enchant.
        if (kept.containsKey(EnchantDef.ONE_FOR_ALL) && kept.size() > 1) {
            List<EnchantDef> strip = new ArrayList<EnchantDef>(kept.keySet());
            for (EnchantDef def : strip) {
                if (def == EnchantDef.ONE_FOR_ALL) continue;
                int tier = kept.remove(def).intValue();
                long base = tierRangeCost(
                        baseFor(baseCoins, refundBasisRarity(def)),
                        tier, 0, multiplierFor(costMultipliers, def.id));
                refunds.add(new MigrationRefund(def.id, def.display,
                        tier, 0, refundBasisRarity(def), base));
                total = saturatingAdd(total, base);
            }
        }
        // Legacy conflict pairs (First Strike/Execute, Lifesteal/
        // Venom, Critical/Combo): keep the more valuable, refund
        // the other in full - both must never proc together.
        boolean strippedConflict = true;
        while (strippedConflict) {
            strippedConflict = false;
            for (EnchantDef a : EnchantDef.values()) {
                if (!kept.containsKey(a)) continue;
                for (EnchantDef b : EnchantDef.values()) {
                    if (b == a || !kept.containsKey(b)
                            || !a.conflictsWith(b)) continue;
                    if (a.isUltimate() && b.isUltimate()) continue;
                    if (a == EnchantDef.ONE_FOR_ALL
                            || b == EnchantDef.ONE_FOR_ALL) continue;
                    long va = tierRangeCost(
                            baseFor(baseCoins, refundBasisRarity(a)),
                            kept.get(a).intValue(), 0,
                            multiplierFor(costMultipliers, a.id));
                    long vb = tierRangeCost(
                            baseFor(baseCoins, refundBasisRarity(b)),
                            kept.get(b).intValue(), 0,
                            multiplierFor(costMultipliers, b.id));
                    EnchantDef strip = va >= vb ? b : a;
                    long base = va >= vb ? vb : va;
                    int tier = kept.remove(strip).intValue();
                    refunds.add(new MigrationRefund(strip.id,
                            strip.display, tier, 0,
                            refundBasisRarity(strip), base));
                    total = saturatingAdd(total, base);
                    strippedConflict = true;
                    break;
                }
                if (strippedConflict) break;
            }
        }
        // Legacy over-cap normal enchants: strip cheapest excess
        // with a full refund (ultimate slot stays separate).
        while (maxNormal > 0 && normalCount(kept) > maxNormal) {
            EnchantDef strip = null;
            long stripValue = Long.MAX_VALUE;
            for (EnchantDef def : EnchantDef.values()) {
                if (def.isUltimate() || !kept.containsKey(def)) {
                    continue;
                }
                long value = tierRangeCost(
                        baseFor(baseCoins, refundBasisRarity(def)),
                        kept.get(def).intValue(), 0,
                        multiplierFor(costMultipliers, def.id));
                if (value < stripValue) {
                    stripValue = value;
                    strip = def;
                }
            }
            if (strip == null) break;
            int tier = kept.remove(strip).intValue();
            refunds.add(new MigrationRefund(strip.id, strip.display,
                    tier, 0, refundBasisRarity(strip), stripValue));
            total = saturatingAdd(total, stripValue);
        }
        boolean changed = !refunds.isEmpty() || !kept.equals(parse(text));
        return new MigrationPlan(kept, unknown.toString(), refunds,
                total, changed);
    }

    private static long baseFor(Map<EnchantDef.Rarity, Long> baseCoins,
                                EnchantDef.Rarity rarity) {
        if (baseCoins == null) return 0;
        Long base = baseCoins.get(rarity);
        return base == null ? 0 : Math.max(0, base.longValue());
    }

    private static double multiplierFor(Map<String, Double> multipliers,
                                        String id) {
        if (multipliers == null) return 1.0;
        Double mult = multipliers.get(id);
        return mult == null ? 1.0 : mult.doubleValue();
    }

    /** Ordered copy in catalogue order (for lore / list output). */
    public static Map<EnchantDef, Integer> ordered(
            Map<EnchantDef, Integer> enchants) {
        Map<EnchantDef, Integer> out =
                new LinkedHashMap<EnchantDef, Integer>();
        if (enchants == null) return out;
        for (EnchantDef def : EnchantDef.values()) {
            Integer t = enchants.get(def);
            if (t != null && t.intValue() > 0) out.put(def, t);
        }
        return out;
    }
}
