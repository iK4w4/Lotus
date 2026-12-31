package io.github.ik4w4.lotus.skills;

import java.util.Locale;

/**
 * Pure skill-buff math. Every buff is a small exact formula of
 * skill level, capped in config; difficulty never scales buffs.
 * Defaults at Lv60: extra drops 15%, damage +12%, crit 9% (x1.5),
 * treasure 12%, catch XP +30%, XP gain +15%, lapis refund 15%,
 * fall damage -30%, block-hold speed +12%, saturation +0.6,
 * ore XP +30%, apple chance 15%. No buff grants a potion effect
 * (perks own those). No Bukkit: unit-tested.
 */
public final class SkillBuffs {
    private SkillBuffs() { }

    /** Percent value at a level: min(max, level * perLevel), >= 0. */
    public static double percentAt(int level, double perLevel, double max) {
        if (level <= 0 || !(perLevel > 0) || !(max > 0)) return 0;
        return Math.min(max, level * perLevel);
    }

    /** Chance roll against a percent (0..100) with a 0..1 roll. */
    public static boolean roll(double percent, double roll01) {
        return percent > 0 && roll01 >= 0 && roll01 * 100.0 < percent;
    }

    /**
     * Potion amplifier from tier thresholds: levels [20,40,60]
     * gives -1 below 20, 0 (I) at 20, 1 (II) at 40, 2 (III) at 60.
     */
    public static int tierAmp(int level, int[] thresholds) {
        int amp = -1;
        if (thresholds != null) {
            for (int i = 0; i < thresholds.length; i++) {
                if (level >= thresholds[i]) amp = i;
            }
        }
        return amp;
    }

    /** Damage after +% and an optional crit multiplier. */
    public static double combatDamage(double base, double damagePercent,
                                      boolean crit, double critMultiplier) {
        if (!(base > 0)) return base;
        double pct = damagePercent > 0 ? damagePercent : 0;
        double out = base * (1.0 + pct / 100.0);
        double mult = critMultiplier > 1.0 ? critMultiplier : 1.0;
        return crit ? out * mult : out;
    }

    /**
     * Damage after a fall-reduction percent. Hard cap 75% total
     * (EFFECT-MATRIX): even a config max of 100 can never grant
     * fall immunity from the Building buff alone.
     */
    public static double reducedDamage(double base, double reductionPercent) {
        if (!(base > 0)) return base;
        double pct = reductionPercent > 0
                ? Math.min(75.0, reductionPercent) : 0;
        return base * (1.0 - pct / 100.0);
    }

    /** Hard cap on total fall-damage reduction % (all sources). */
    public static final double FALL_REDUCTION_CAP_PERCENT = 75.0;

    /**
     * Minimum fall damage that must survive: (100-cap)% of the
     * original BASE damage, pre-absorption. Cap clamped to at
     * most 75 - fall damage is never fully negated, with or
     * without LotusShop/LotusEnchants enforcing the same floor.
     */
    public static double fallDamageFloor(double originalBase,
                                         double capPercent) {
        if (!(originalBase > 0)) return 0.0;
        double cap = Math.max(0.0, Math.min(
                FALL_REDUCTION_CAP_PERCENT, capPercent));
        if (Double.isNaN(cap)) cap = FALL_REDUCTION_CAP_PERCENT;
        return originalBase * (1.0 - cap / 100.0);
    }

    /**
     * Expected bonus XP for a percent bonus, as whole XP with
     * probabilistic rounding: bonus = floor(expected), plus 1
     * when the roll falls under the fractional part. Expected
     * value is exactly amount * percent / 100.
     */
    public static long bonusXp(long amount, double percent, double roll01) {
        if (amount <= 0 || !(percent > 0)) return 0;
        double expected = amount * percent / 100.0;
        long whole = (long) Math.floor(expected);
        return whole + (roll01 < expected - whole ? 1 : 0);
    }

    /** Saturation gained per harvest: min(max, level * perLevel). */
    public static double saturationAt(int level, double perLevel, double max) {
        return percentAt(level, perLevel, max);
    }

    /** "15%", "0.25%", "12.5%" - trimmed, locale-independent. */
    public static String formatPercent(double percent) {
        return formatNumber(percent) + "%";
    }

    /** "0.6", "15", "0.25" - trimmed, locale-independent. */
    public static String formatNumber(double value) {
        if (value == Math.floor(value) && !Double.isInfinite(value)) {
            return String.valueOf((long) value);
        }
        String s = String.format(Locale.ROOT, "%.2f", value);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Roman numeral for potion tiers (1 -> I, 3 -> III). */
    public static String roman(int n) {
        String[] table = {"I", "II", "III", "IV", "V", "VI", "VII",
                "VIII", "IX", "X", "XI"};
        return n >= 1 && n <= table.length ? table[n - 1]
                : String.valueOf(n);
    }

    /**
     * Parse /lotus skills buffs arguments (tokens after "buffs"):
     *   []                -> {"state", null, null}
     *   [on|off]          -> {"global", null, "on"/"off"}
     *   [&lt;skill&gt; on|off] -> {"skill", skillKey, "on"/"off"}
     * Anything else -> null (usage). Skill validity is the
     * caller's check (Skill.byKey).
     */
    public static String[] parseBuffsCommand(String[] args) {
        if (args == null) return null;
        if (args.length == 0) return new String[]{"state", null, null};
        if (args.length == 1 && isOnOff(args[0])) {
            return new String[]{"global", null,
                    args[0].toLowerCase(Locale.ROOT)};
        }
        if (args.length == 2 && isOnOff(args[1])) {
            return new String[]{"skill",
                    args[0].toLowerCase(Locale.ROOT),
                    args[1].toLowerCase(Locale.ROOT)};
        }
        return null;
    }

    private static boolean isOnOff(String s) {
        return s != null && (s.equalsIgnoreCase("on")
                || s.equalsIgnoreCase("off"));
    }
}
