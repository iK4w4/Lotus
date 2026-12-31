package io.github.ik4w4.lotus.shop;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure perk math, no Bukkit. Unit-tested by ShopLogicTest.
 *
 * Tiers are 1..5 (I/II/III/IV/V); tier 0 = not owned. Legacy owned
 * perks (pre-tier CSV in shop.db) migrate to tier I exactly and an
 * owned tier III stays tier III: no loss, no re-charge, IV/V are
 * simply the next purchases. Perk prices are NEVER difficulty-scaled
 * and perks are not sellable, so there is no buy/sell arbitrage.
 *
 * Default price law: I = 1x, II = 3x, III = 8x, IV = 16x, V = 32x
 * the tier I price (60x in total per perk).
 *
 * Hard caps (config values are clamped to these, never above):
 * potion amplifier 4 (level V; only Haste/Luck reach it -
 * Jump Boost hard-caps at amplifier 2 = level III,
 * no Resistance/Regeneration/Speed/Strength potion perk exists),
 * XP Boost +80%, Coin Boost +75%, flat Resistance 25%, Might
 * +10% mob damage, Dodge 5%, Endurance 50%, Durability Soul 50%,
 * Elytra Guard / Antidote / Keeper / Second Wind 100%. Magnet
 * has no perk owner at all (skill-only, LotusSkills). Fall
 * damage is special: TOTAL reduction from every source in the
 * damage event (Fall Guard, flat Resistance, vanilla Feather
 * Falling, Feather Falling+, Building buff) caps at 75%, never
 * 100% - see cappedFallTarget.
 */
public final class PerkMath {
    private PerkMath() {}

    public static final int MAX_TIER = 5;
    public static final int MAX_AMPLIFIER = 4; // Haste/Luck V; no Resistance/Regen potion perk exists
    /** Jump Boost hard cap: amplifier 2 = level III (Leap max). */
    public static final int MAX_JUMP_AMPLIFIER = 2;
    /** Leap tiers I..III only; IV/V removed (Jump V too much). */
    public static final int LEAP_MAX_TIER = 3;
    /** Coin Boost hard cap; also the arbitrage-audit worst case. */
    public static final double MAX_BOOST_PERCENT = 75.0;
    public static final double MAX_COIN_BOOST_PERCENT = 75.0;
    public static final double MAX_XP_BOOST_PERCENT = 80.0;
    public static final double MAX_RESISTANCE_PERCENT = 25.0;
    public static final double MAX_MIGHT_PERCENT = 10.0;
    public static final double MAX_DODGE_PERCENT = 5.0;
    /** Total fall-damage reduction cap, all sources combined. */
    public static final double MAX_FALL_REDUCTION_PERCENT = 75.0;
    /** Default price multipliers for tiers I..V (sum 60). */
    public static final long[] PRICE_LAW = {1L, 3L, 8L, 16L, 32L};

    public static int clampTier(int tier) {
        return tier < 0 ? 0 : tier > MAX_TIER ? MAX_TIER : tier;
    }

    public static String roman(int tier) {
        switch (clampTier(tier)) {
            case 1: return "I";
            case 2: return "II";
            case 3: return "III";
            case 4: return "IV";
            case 5: return "V";
            default: return "-";
        }
    }

    /** Default-law price of one tier (1-based) from its tier I price. */
    public static long lawPrice(long tier1Price, int tier) {
        if (tier1Price < 0 || tier < 1 || tier > MAX_TIER) return -1L;
        return tier1Price * PRICE_LAW[tier - 1];
    }

    /** Full default-law price table I..V for a tier I price. */
    public static long[] lawPrices(long tier1Price) {
        long[] out = new long[MAX_TIER];
        for (int t = 1; t <= MAX_TIER; t++) out[t - 1] = lawPrice(tier1Price, t);
        return out;
    }

    /**
     * Migration price table: keep every configured price exactly and
     * append default-law tiers (from the configured tier I price) up
     * to MAX_TIER. An old I..III entry gains IV = 16x I and V = 32x I;
     * what owners already paid for I..III never changes.
     */
    public static long[] appendLawTiers(long[] existing) {
        if (existing == null || existing.length == 0) return new long[0];
        if (existing.length >= MAX_TIER) {
            long[] out = new long[MAX_TIER];
            System.arraycopy(existing, 0, out, 0, MAX_TIER);
            return out;
        }
        long[] out = new long[MAX_TIER];
        System.arraycopy(existing, 0, out, 0, existing.length);
        for (int t = existing.length + 1; t <= MAX_TIER; t++) {
            out[t - 1] = lawPrice(existing[0], t);
        }
        return out;
    }

    /** SkyBlock tier pips, e.g. tier III of V: filled x3, empty x2. */
    public static String tierPips(int tier, int maxTier) {
        int max = Math.max(0, Math.min(maxTier, MAX_TIER));
        int owned = Math.max(0, Math.min(tier, max));
        StringBuilder sb = new StringBuilder("&a");
        for (int i = 0; i < owned; i++) sb.append('\u25cf');
        sb.append("&7");
        for (int i = owned; i < max; i++) sb.append('\u25cb');
        return sb.toString();
    }

    /** Rarity label for an owned tier (0 = not owned yet). */
    public static String rarityForTier(int tier) {
        switch (clampTier(tier)) {
            case 1: return "UNCOMMON";
            case 2: return "RARE";
            case 3: return "EPIC";
            case 4: return "LEGENDARY";
            case 5: return "MYTHIC";
            default: return "COMMON";
        }
    }

    public static String rarityColor(String rarity) {
        if ("UNCOMMON".equals(rarity)) return "&a";
        if ("RARE".equals(rarity)) return "&9";
        if ("EPIC".equals(rarity)) return "&5";
        if ("LEGENDARY".equals(rarity)) return "&6";
        if ("MYTHIC".equals(rarity)) return "&d";
        return "&f";
    }

    /** Price to go from currentTier to currentTier+1, or -1 at max/none. */
    public static long nextPrice(long[] prices, int currentTier) {
        if (prices == null || currentTier < 0
                || currentTier >= prices.length
                || currentTier >= MAX_TIER) return -1L;
        return prices[currentTier];
    }

    /** Exact sum of every tier price in the array. */
    public static long totalCost(long[] prices) {
        long sum = 0L;
        if (prices != null) {
            for (int i = 0; i < prices.length && i < MAX_TIER; i++) {
                if (prices[i] > 0) sum += prices[i];
            }
        }
        return sum;
    }

    /** Exact remaining cost to max from currentTier. */
    public static long remainingCost(long[] prices, int currentTier) {
        long sum = 0L;
        if (prices != null) {
            for (int i = Math.max(0, currentTier);
                    i < prices.length && i < MAX_TIER; i++) {
                if (prices[i] > 0) sum += prices[i];
            }
        }
        return sum;
    }

    /**
     * Difficulty cost scaling: perk tier prices are normal-preset
     * base values; the charge is base x shopPrice (super-easy
     * 0.75, easy 0.9, normal 1, hard 1.25), rounded, positive
     * never below 1. Same law as every coin cost.
     */
    public static long scaledPrice(long base, double shopPrice) {
        if (base <= 0) return base;
        double f = (Double.isNaN(shopPrice) || Double.isInfinite(shopPrice)
                || shopPrice <= 0.0) ? 1.0 : shopPrice;
        return Math.max(1L, Math.round(base * f));
    }

    /** Remaining cost with each tier scaled (exact GUI total). */
    public static long remainingCostScaled(long[] prices, int currentTier,
            double shopPrice) {
        long sum = 0L;
        if (prices != null) {
            for (int i = Math.max(0, currentTier);
                    i < prices.length && i < MAX_TIER; i++) {
                if (prices[i] > 0) sum += scaledPrice(prices[i], shopPrice);
            }
        }
        return sum;
    }

    public enum ClickAction { BUY, TOGGLE, NONE }

    /**
     * GUI click policy: left-click buys/upgrades (left-click on a
     * maxed perk toggles it), right-click toggles any owned perk.
     * Right-click on an unowned perk still routes to TOGGLE so the
     * player gets the exact "not owned" message instead of silence.
     * Shift-click is kept as a toggle alias by the GUI layer.
     */
    public static ClickAction clickAction(int tier, int maxTier,
                                          boolean rightClick) {
        if (maxTier <= 0) return ClickAction.NONE;
        if (rightClick) return ClickAction.TOGGLE;
        if (tier <= 0) return ClickAction.BUY;
        return tier >= maxTier ? ClickAction.TOGGLE : ClickAction.BUY;
    }

    /**
     * One potion token from an effects list: "NAME" uses the perk's
     * amplifier for the tier, "NAME:amplifier" pins that effect's own
     * amplifier (0-based, hard-capped). This is how tier IV/V bundles
     * add a level I/II secondary effect beside a level III primary
     * without raising any single potion past level III.
     */
    public static String effectName(String token) {
        if (token == null) return "";
        int colon = token.lastIndexOf(':');
        String name = colon > 0 ? token.substring(0, colon) : token;
        return name.trim().toUpperCase();
    }

    /**
     * Canonical effect name: old/new spellings of one effect are
     * the same effect (JUMP = JUMP_BOOST, DAMAGE_RESISTANCE =
     * RESISTANCE, FAST_DIGGING = HASTE, SLOW_DIGGING =
     * MINING_FATIGUE, INCREASE_DAMAGE = STRENGTH, HEAL =
     * INSTANT_HEALTH, HARM = INSTANT_DAMAGE, CONFUSION = NAUSEA).
     * Perk effect lists carry both spellings as tier fallbacks;
     * without canonicalising, a modern server can resolve them to
     * two distinct types and apply the effect twice.
     */
    public static String canonicalEffectName(String name) {
        String n = name == null ? "" : name.trim().toUpperCase();
        if (n.equals("JUMP")) return "JUMP_BOOST";
        if (n.equals("DAMAGE_RESISTANCE")) return "RESISTANCE";
        if (n.equals("FAST_DIGGING")) return "HASTE";
        if (n.equals("SLOW_DIGGING")) return "MINING_FATIGUE";
        if (n.equals("INCREASE_DAMAGE")) return "STRENGTH";
        if (n.equals("HEAL")) return "INSTANT_HEALTH";
        if (n.equals("HARM")) return "INSTANT_DAMAGE";
        if (n.equals("CONFUSION")) return "NAUSEA";
        return n;
    }

    /** Spellings to try when resolving a canonical name, best first. */
    public static String effectNameAliases(String canonical) {
        if ("JUMP_BOOST".equals(canonical)) return "JUMP_BOOST,JUMP";
        if ("RESISTANCE".equals(canonical)) {
            return "RESISTANCE,DAMAGE_RESISTANCE";
        }
        if ("HASTE".equals(canonical)) return "HASTE,FAST_DIGGING";
        if ("MINING_FATIGUE".equals(canonical)) {
            return "MINING_FATIGUE,SLOW_DIGGING";
        }
        if ("STRENGTH".equals(canonical)) {
            return "STRENGTH,INCREASE_DAMAGE";
        }
        if ("INSTANT_HEALTH".equals(canonical)) {
            return "INSTANT_HEALTH,HEAL";
        }
        if ("INSTANT_DAMAGE".equals(canonical)) {
            return "INSTANT_DAMAGE,HARM";
        }
        if ("NAUSEA".equals(canonical)) return "NAUSEA,CONFUSION";
        return canonical;
    }

    /**
     * Merge one perk's effect tokens into canonical-name ->
     * highest amplifier. The default table has exactly one owner
     * per effect; this merge is the safety net for custom config
     * duplicates (warned at load), keeping only the highest
     * amplifier per effect, never a stacked duplicate.
     */
    public static void mergeEffectAmplifiers(
            java.util.Map<String, Integer> into, String effects,
            int fallbackAmplifier) {
        mergeEffectAmplifiers(into, effects, fallbackAmplifier,
                MAX_AMPLIFIER);
    }

    /** As above with an admin-configured amplifier cap. */
    public static void mergeEffectAmplifiers(
            java.util.Map<String, Integer> into, String effects,
            int fallbackAmplifier, int maxAmplifier) {
        if (into == null || effects == null || effects.isEmpty()) return;
        for (String token : effects.split(",")) {
            String name = canonicalEffectName(effectName(token));
            if (name.isEmpty()) continue;
            int amp = capAmplifierFor(name, Math.max(0,
                    Math.min(maxAmplifier, effectAmplifierRaw(
                            token, fallbackAmplifier))));
            Integer prev = into.get(name);
            if (prev == null || amp > prev.intValue()) {
                into.put(name, Integer.valueOf(amp));
            }
        }
    }

    private static int effectAmplifierRaw(String token, int fallback) {
        if (token != null) {
            int colon = token.lastIndexOf(':');
            if (colon > 0 && colon < token.length() - 1) {
                try {
                    return Integer.parseInt(
                            token.substring(colon + 1).trim());
                } catch (NumberFormatException bad) {
                    // fall through
                }
            }
        }
        return fallback;
    }

    public static int effectAmplifier(String token, int fallback) {
        if (token != null) {
            int colon = token.lastIndexOf(':');
            if (colon > 0 && colon < token.length() - 1) {
                try {
                    return capAmplifierFor(
                            canonicalEffectName(effectName(token)),
                            Integer.parseInt(token.substring(
                                    colon + 1).trim()));
                } catch (NumberFormatException bad) {
                    // fall through to the perk amplifier
                }
            }
        }
        return capAmplifier(fallback);
    }

    /**
     * Per-effect amplifier hard cap: Jump Boost never passes
     * level III (amplifier 2) from any Lotus perk/config token;
     * every other effect caps at MAX_AMPLIFIER (Haste/Luck V).
     * Vanilla potions a player brews are vanilla, untouched.
     */
    public static int capAmplifierFor(String canonicalName,
                                      int amplifier) {
        int cap = "JUMP_BOOST".equals(canonicalName)
                ? MAX_JUMP_AMPLIFIER : MAX_AMPLIFIER;
        return amplifier < 0 ? 0
                : amplifier > cap ? cap : amplifier;
    }

    /**
     * Exact refund for Leap tiers removed above III: sum of the
     * default-law prices of tiers IV..ownedTier (tier I 3,000:
     * IV = 48,000, V = 96,000; owned V refunds 144,000).
     */
    public static long leapRefund(int ownedTier, long tier1Price) {
        long refund = 0L;
        for (int t = LEAP_MAX_TIER + 1;
                t <= clampTier(ownedTier); t++) {
            long price = lawPrice(tier1Price, t);
            if (price > 0) refund += price;
        }
        return refund;
    }

    /** Amplifier for a tier, hard-capped at MAX_AMPLIFIER. */
    public static int capAmplifier(int amplifier) {
        return amplifier < 0 ? 0
                : amplifier > MAX_AMPLIFIER ? MAX_AMPLIFIER : amplifier;
    }

    /**
     * Clamp a perk's numeric tier value to its hard cap by id.
     * Unknown/custom ids pass through (clamped to >= 0).
     */
    public static double capValue(String id, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) {
            return 0.0;
        }
        if (id == null) return value;
        if (id.equals("xp_boost")) {
            return Math.min(value, MAX_XP_BOOST_PERCENT);
        }
        if (id.equals("coin_boost")) {
            return Math.min(value, MAX_COIN_BOOST_PERCENT);
        }
        if (id.equals("might")) {
            return Math.min(value, MAX_MIGHT_PERCENT);
        }
        if (id.equals("dodge")) {
            return Math.min(value, MAX_DODGE_PERCENT);
        }
        if (id.equals("endurance") || id.equals("durability_soul")) {
            return Math.min(value, 50.0);
        }
        if (id.equals("elytra_guard") || id.equals("antidote")) {
            return Math.min(value, 100.0);
        }
        if (id.equals("resistance")) {
            return Math.min(value, MAX_RESISTANCE_PERCENT);
        }
        if (id.equals("fall_guard")) {
            return Math.min(value, MAX_FALL_REDUCTION_PERCENT);
        }
        if (id.equals("keeper") || id.equals("second_wind")) {
            return Math.min(value, 100.0);
        }
        if (id.equals("shop_discount")) {
            return Math.min(value, 5.0);
        }
        if (id.equals("vampire")) return Math.min(value, 20.0);
        if (id.equals("swift") || id.equals("swim_soul")
                || id.equals("water_breathing")) {
            return Math.min(value, 50.0);
        }
        if (id.equals("fire_resistance")) return Math.min(value, 100.0);
        if (id.equals("night_eyes")) return Math.min(value, 24.0);
        if (id.equals("armor") || id.equals("regeneration")) {
            return Math.min(value, 5.0);
        }
        return value;
    }

    /**
     * Swim Soul exact effect (Paper ShopService.perkTick = mod
     * ShopModule.swimTick, every 10 ticks = 0.5s while in water,
     * not spectator, velocity lengthSquared > 0.0001): the whole
     * velocity vector (all axes) is multiplied by
     * 1 + value/1000. Tier values 10/20/30/40/50 (capValue caps
     * swim_soul at 50) therefore add exactly +1/+2/+3/+4/+5%
     * velocity per 0.5s application, compounding with vanilla
     * water drag/input and Dolphin's Grace (amplifier 0, all
     * tiers) on top. It is NOT +10..50% steady swim speed; lore
     * must show the per-application percent (value/10).
     * No velocity cap in code. Stacks multiplicatively with
     * Depth Strider+ (horizontal-only factor every 20 ticks).
     */
    public static double swimVelocityFactor(double swimSoulValue) {
        double v = swimSoulValue;
        if (Double.isNaN(v) || v <= 0) return 1.0;
        return 1.0 + v / 100.0 * 0.10;
    }

    /**
     * Smooth per-tick form of the same push (2026-12-31 water-lag
     * fix): one setVelocity burst every 10 ticks (+1..5% at once)
     * arrives as a visible surge/rubber-band at ~100ms ping, worst
     * stacked with Depth Strider+. Applying the 10th root every
     * tick compounds to the EXACT same factor per 0.5s
     * (perTick^10 == swimVelocityFactor) with no burst: tier V is
     * +0.489%/tick instead of +5% twice a second.
     */
    public static double swimVelocityFactorPerTick(
            double swimSoulValue) {
        return Math.pow(swimVelocityFactor(swimSoulValue), 0.1);
    }

    /** Exact displayed Swim Soul percent: +value/10% velocity/0.5s. */
    public static double swimVelocityPercentPerHalfSecond(
            double swimSoulValue) {
        double v = swimSoulValue;
        if (Double.isNaN(v) || v <= 0) return 0.0;
        return v / 10.0;
    }

    /** Damage dealt after a Might percent (hard cap +10%). */
    public static double boostedDamage(double damage, double percent) {
        if (damage <= 0) return 0.0;
        double pct = Math.max(0.0, Math.min(MAX_MIGHT_PERCENT, percent));
        if (Double.isNaN(pct)) pct = 0.0;
        return damage * (1.0 + pct / 100.0);
    }

    /** Boosted coin amount: base + floor(base * percent / 100). */
    public static long boostedCoins(long base, double percent) {
        if (base <= 0) return 0L;
        double pct = Math.max(0.0, Math.min(MAX_BOOST_PERCENT, percent));
        if (Double.isNaN(pct)) pct = 0.0;
        return base + (long) Math.floor(base * pct / 100.0);
    }

    /** Damage after a percent reduction, floored at 0. */
    public static double reducedDamage(double damage, double percent) {
        if (damage <= 0) return 0.0;
        double pct = Math.max(0.0, Math.min(100.0, percent));
        if (Double.isNaN(pct)) pct = 0.0;
        return damage * (1.0 - pct / 100.0);
    }

    /**
     * Combined fall reduction percent of any number of sources,
     * multiplicative, hard-capped at 75%: stacking Fall Guard V
     * (75%) with Building (-30%), Feather Falling+ and Resistance
     * still leaves exactly 25% of the fall damage. Never immunity.
     */
    public static double combinedFallReduction(double... percents) {
        double remaining = 1.0;
        if (percents != null) {
            for (double pct : percents) {
                double p = Math.max(0.0, Math.min(100.0, pct));
                if (Double.isNaN(p)) p = 0.0;
                remaining *= 1.0 - p / 100.0;
            }
        }
        return Math.min(MAX_FALL_REDUCTION_PERCENT,
                (1.0 - remaining) * 100.0);
    }

    /**
     * Shared fall cap, enforced by the Shop damage handler at
     * HIGHEST priority (after Skills Building at HIGH and after any
     * Feather Falling+ handler, which must run at HIGH or below):
     * the target pre-absorption fall damage is the current damage
     * reduced by the perk percent, but never below 25% of the
     * event's original BASE damage. Prior handlers/vanilla modifiers
     * that already pushed damage under that floor are raised back
     * to it, so the total reduction from the original BASE can
     * never exceed 75% no matter how sources stack.
     */
    public static double cappedFallTarget(double originalBase,
                                          double currentDamage,
                                          double perkReductionPercent) {
        if (originalBase <= 0) return currentDamage;
        double pct = Math.max(0.0, Math.min(
                MAX_FALL_REDUCTION_PERCENT, perkReductionPercent));
        if (Double.isNaN(pct)) pct = 0.0;
        double reduced = currentDamage * (1.0 - pct / 100.0);
        double floor = originalBase
                * (1.0 - MAX_FALL_REDUCTION_PERCENT / 100.0);
        return Math.max(reduced, floor);
    }

    /** Hard cap on TOTAL non-fall Lotus damage reduction %. */
    public static final double MAX_DAMAGE_REDUCTION_PERCENT = 75.0;

    /**
     * Combined non-fall reduction % of any number of Lotus sources,
     * multiplicative, hard-capped at the configured cap (itself
     * clamped to at most 75).
     */
    public static double combinedDamageReduction(double capPercent,
                                                 double... percents) {
        double cap = Math.max(0.0, Math.min(
                MAX_DAMAGE_REDUCTION_PERCENT, capPercent));
        if (Double.isNaN(cap)) cap = MAX_DAMAGE_REDUCTION_PERCENT;
        double remaining = 1.0;
        if (percents != null) {
            for (double pct : percents) {
                double v = Math.max(0.0, Math.min(100.0, pct));
                if (Double.isNaN(v)) v = 0.0;
                remaining *= 1.0 - v / 100.0;
            }
        }
        return Math.min(cap, Math.max(0.0, (1.0 - remaining) * 100.0));
    }

    /**
     * Minimum non-fall damage that must survive Lotus reductions:
     * (100-cap)% of the pre-Lotus (post-vanilla, pre-absorption)
     * damage. Cap clamped to at most 75.
     */
    public static double damageFloor(double originalDamage,
                                     double capPercent) {
        if (!(originalDamage > 0)) return 0.0;
        double cap = Math.max(0.0, Math.min(
                MAX_DAMAGE_REDUCTION_PERCENT, capPercent));
        if (Double.isNaN(cap)) cap = MAX_DAMAGE_REDUCTION_PERCENT;
        return originalDamage * (1.0 - cap / 100.0);
    }

    /**
     * Armor perk absorption refresh gate: the grant refills at most
     * once per interval (the perk timer runs every 60s; 55s here,
     * like Regeneration, so timer phase never skips a minute).
     * Toggling the perk off/on, buying another perk, relogging or
     * any other applyPerks call inside the interval refills
     * nothing. lastGrantMs <= 0 = never granted = ready.
     */
    public static final long ARMOR_REFRESH_MS = 55000L;

    public static boolean armorRefreshReady(long lastGrantMs,
                                            long nowMs) {
        return lastGrantMs <= 0
                || nowMs - lastGrantMs >= ARMOR_REFRESH_MS;
    }

    /**
     * Absorption amount after an Armor apply: never lowers current
     * absorption (a golden apple's hearts stay). A ready refresh
     * tops up to the full grant. Inside the refresh interval only
     * a tier upgrade's increase over the previous grant is added
     * (paid for), never a refill of consumed hearts.
     */
    public static double armorAbsorptionTarget(double current,
            double grant, double previousGrant, boolean refreshReady) {
        double cur = Math.max(0.0, current);
        if (!(grant > 0)) return cur;
        if (refreshReady) return Math.max(cur, grant);
        double upgrade = Math.max(0.0, grant - Math.max(0.0, previousGrant));
        return Math.min(grant, cur + upgrade) > cur
                ? Math.min(grant, cur + upgrade) : cur;
    }

    /** Combined multiplicative reduction percent of two percents. */
    public static double combinedReduction(double a, double b) {
        double fa = 1.0 - Math.max(0.0, Math.min(100.0, a)) / 100.0;
        double fb = 1.0 - Math.max(0.0, Math.min(100.0, b)) / 100.0;
        return (1.0 - fa * fb) * 100.0;
    }


    /** Second Wind ready when the cooldown has fully elapsed. */
    public static boolean secondWindReady(long lastUseMs, long nowMs,
                                          long cooldownMinutes) {
        if (lastUseMs <= 0) return true;
        return nowMs - lastUseMs >= Math.max(0L, cooldownMinutes) * 60000L;
    }

    /** Milliseconds left on a cooldown, 0 when ready. */
    public static long cooldownLeftMs(long lastUseMs, long nowMs,
                                      long cooldownMinutes) {
        if (lastUseMs <= 0) return 0L;
        long left = lastUseMs + Math.max(0L, cooldownMinutes) * 60000L - nowMs;
        return Math.max(0L, left);
    }

    /**
     * Duplicate-effect detector: canonical effect name -> perk ids
     * granting it at any tier. Unique-owner rule: every entry must
     * have exactly one perk id. Used by tests over PerkDefaults.
     */
    public static java.util.Map<String, java.util.Set<String>>
            effectOwners(java.util.Map<String, String[]> effectsByPerk) {
        java.util.Map<String, java.util.Set<String>> owners =
                new java.util.TreeMap<String, java.util.Set<String>>();
        if (effectsByPerk != null) {
            for (java.util.Map.Entry<String, String[]> e
                    : effectsByPerk.entrySet()) {
                if (e.getValue() == null) continue;
                for (String tierEffects : e.getValue()) {
                    if (tierEffects == null) continue;
                    for (String token : tierEffects.split(",")) {
                        String name = canonicalEffectName(
                                effectName(token));
                        if (name.isEmpty()) continue;
                        java.util.Set<String> set = owners.get(name);
                        if (set == null) {
                            set = new TreeSet<String>();
                            owners.put(name, set);
                        }
                        set.add(e.getKey());
                    }
                }
            }
        }
        return owners;
    }

    /** Sane cap for one XP-gain event (dragon orb is 12,000). */
    public static final int MAX_XP_GAIN_PER_EVENT = 20000;
    public static int cappedXpGain(long amount) {
        if (amount <= 0) return 0;
        return (int) Math.min(MAX_XP_GAIN_PER_EVENT, amount);
    }

    // ---------- vanilla XP curve (Keeper) ----------
    /** Total XP needed to reach a level (vanilla formula). */
    public static long totalXpForLevel(int level) {
        if (level <= 0) return 0L;
        if (level <= 16) return (long) level * level + 6L * level;
        if (level <= 31) {
            return (long) Math.floor(2.5 * level * level - 40.5 * level + 360);
        }
        return (long) Math.floor(4.5 * level * level - 162.5 * level + 2220);
    }

    /** XP needed to go from level to level+1 (vanilla formula). */
    public static long xpToNextLevel(int level) {
        if (level < 0) level = 0;
        if (level <= 15) return 2L * level + 7L;
        if (level <= 30) return 5L * level - 38L;
        return 9L * level - 158L;
    }

    /** Level for a total XP amount (largest level whose total fits). */
    public static int levelForTotalXp(long totalXp) {
        if (totalXp <= 0) return 0;
        int level = 0;
        while (level < 1000 && totalXpForLevel(level + 1) <= totalXp) level++;
        return level;
    }

    /** Kept XP on death: floor(total * percent / 100), percent capped. */
    public static long keptXp(long totalXp, double percent) {
        if (totalXp <= 0) return 0L;
        double pct = Math.max(0.0, Math.min(100.0, percent));
        if (Double.isNaN(pct)) pct = 0.0;
        return (long) Math.floor(totalXp * pct / 100.0);
    }

    // ---------- persistence encoding ----------
    /**
     * Serialize tiers as "id:tier,id:tier" sorted by id, tier 0 omitted.
     * The legacy perks CSV (ids only) is written alongside it in the DB
     * so a downgrade still sees owned perks.
     */
    public static String serializeTiers(Map<String, Integer> tiers) {
        StringBuilder sb = new StringBuilder();
        if (tiers != null) {
            for (String id : new TreeSet<String>(tiers.keySet())) {
                Integer t = tiers.get(id);
                int tier = t == null ? 0 : clampTier(t.intValue());
                if (id == null || id.isEmpty() || tier <= 0) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(id).append(':').append(tier);
            }
        }
        return sb.toString();
    }

    /** Parse "id:tier,..." defensively; bad entries are skipped. */
    public static Map<String, Integer> parseTiers(String text) {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        if (text == null || text.trim().isEmpty()) return out;
        for (String part : text.split(",")) {
            String p = part.trim().toLowerCase();
            int colon = p.lastIndexOf(':');
            if (colon <= 0) continue;
            String id = p.substring(0, colon).trim();
            int tier;
            try {
                tier = Integer.parseInt(p.substring(colon + 1).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            tier = clampTier(tier);
            if (!id.isEmpty() && tier > 0) out.put(id, Integer.valueOf(tier));
        }
        return out;
    }

    /**
     * Legacy migration: a pre-tier owned set becomes tier I for every
     * id. Nothing is lost and nothing is re-charged.
     */
    public static Map<String, Integer> migrateLegacy(Set<String> ownedIds) {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        if (ownedIds != null) {
            for (String id : ownedIds) {
                if (id != null && !id.trim().isEmpty()) {
                    out.put(id.trim().toLowerCase(), Integer.valueOf(1));
                }
            }
        }
        return out;
    }

    /** Parse a plain id CSV (legacy perks / toggled-off list). */
    public static java.util.Set<String> parseIds(String csv) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (csv == null || csv.trim().isEmpty()) return out;
        for (String part : csv.split(",")) {
            String p = part.trim().toLowerCase();
            if (!p.isEmpty()) out.add(p);
        }
        return out;
    }

    public static String serializeIds(Set<String> ids) {
        StringBuilder sb = new StringBuilder();
        if (ids != null) {
            for (String id : new TreeSet<String>(ids)) {
                if (id == null || id.isEmpty()) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(id);
            }
        }
        return sb.toString();
    }
}
