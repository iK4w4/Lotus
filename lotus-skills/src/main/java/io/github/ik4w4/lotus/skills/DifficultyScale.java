package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;

import java.util.Locale;

/**
 * Core difficulty preset multipliers, read live at each award point.
 * Config values in this module are the NORMAL preset base values;
 * nothing is baked into the tables - scaling happens only here, when
 * XP/coins are actually granted (and in GUI lore showing the grant).
 *
 * Fallback is 1.0 (normal) when LotusCore is absent, returns no
 * difficulty, or is an older Core without difficulty() / Difficulty
 * (NoSuchMethodError / NoClassDefFoundError). Difficulty is never held
 * in a field, parameter or local of this class, so loading this class
 * against an old Core cannot fail verification; the linkage error
 * surfaces inside the try blocks below instead.
 */
public final class DifficultyScale {
    private DifficultyScale() { }

    public static double skillXp() {
        try {
            LotusCoreApi api = LotusCoreApi.get();
            return api == null || api.difficulty() == null
                    ? 1.0 : api.difficulty().skillXp;
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            return 1.0;
        }
    }

    public static double levelXp() {
        try {
            LotusCoreApi api = LotusCoreApi.get();
            return api == null || api.difficulty() == null
                    ? 1.0 : api.difficulty().levelXp;
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            return 1.0;
        }
    }

    public static double coins() {
        try {
            LotusCoreApi api = LotusCoreApi.get();
            return api == null || api.difficulty() == null
                    ? 1.0 : api.difficulty().coins;
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            return 1.0;
        }
    }

    /**
     * Scale a base amount by a multiplier via Core's Difficulty.scale.
     * Zero/negative bases pass through untouched (no reward stays no
     * reward at any preset). Old Core without Difficulty: plain round,
     * which with the 1.0 fallback multipliers above is the identity.
     */
    public static long scale(long base, double multiplier) {
        if (base <= 0) return base;
        try {
            return Difficulty.scale(base, multiplier);
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            return Math.round(base * multiplier);
        }
    }

    public static long scaleSkillXp(long base) { return scale(base, skillXp()); }
    public static long scaleLevelXp(long base) { return scale(base, levelXp()); }
    public static long scaleCoins(long base) { return scale(base, coins()); }

    /**
     * Quest coin rewards: coins multiplier floored at 1.0. Quest
     * pricing is ~3x sell value at normal; on hard (coins 0.75)
     * it fell to 2.25x, under the 2.3625 stress line (Coin Boost
     * V + market), so selling quest items beat collecting. The
     * floor keeps collecting the right move at every preset.
     */
    public static long scaleQuestCoins(long base) {
        return scale(base, Math.max(1.0, coins()));
    }

    /** Current skillXp multiplier (for exact job-pay display). */
    public static double skillXpMultiplier() { return skillXp(); }

    /**
     * Effective job pay per GRANTED skill XP, for GUI lore. Pay is
     * charged on base (pre-difficulty) XP x pay-per-xp x coins, so
     * every coin reward scales exactly once by coins; granted XP
     * is skillXp-scaled, hence per-granted-XP = pay x coins /
     * skillXp (super-easy Hunter: 2x2/2.6667 = 1.5). Before this,
     * pay used granted XP x coins = 5.33x per action super-easy,
     * a double-scale.
     */
    public static double effectiveJobPay(long payPerXp,
            double coinsMultiplier, double skillXpMultiplier) {
        double sx = (Double.isNaN(skillXpMultiplier)
                || Double.isInfinite(skillXpMultiplier)
                || skillXpMultiplier <= 0.0) ? 1.0 : skillXpMultiplier;
        return payPerXp * coinsMultiplier / sx;
    }

    /**
     * Rate for GUI lore: "4", "4.5", "10.67", "1,300.5" - comma-grouped
     * whole part, no trailing zeros.
     */
    public static String formatRate(double rate) {
        if (Double.isNaN(rate) || Double.isInfinite(rate)) {
            return String.valueOf(rate);
        }
        if (rate == Math.floor(rate)) {
            return CoinMath.format((long) rate);
        }
        String s = String.format(Locale.ROOT, "%.2f", rate);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        int dot = s.indexOf('.');
        String whole = dot < 0 ? s : s.substring(0, dot);
        String rest = dot < 0 ? "" : s.substring(dot);
        try {
            return CoinMath.format(Long.parseLong(whole)) + rest;
        } catch (NumberFormatException e) {
            return s;
        }
    }
}
