package io.github.ik4w4.lotus.enchants;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;

/**
 * Difficulty multipliers from LotusCore (preset chosen in Core config).
 * Config prices in this module are the NORMAL-preset base values;
 * Coin costs scale by shopPrice and Coin rewards (Scavenger) by coins
 * at use time, so a preset change needs no config edit here.
 * XP-level costs are never scaled.
 *
 * Fallback is exactly 1.0 (normal) when Core is absent, difficulty()
 * returns null, or the running Core is an older build without the
 * difficulty API. Same shape as LotusWorld's WorldDifficulty.
 */
final class EnchantsDifficulty {
    private EnchantsDifficulty() { }

    private static Difficulty current() {
        try {
            LotusCoreApi api = LotusCoreApi.get();
            if (api == null) return null;
            return api.difficulty();
        } catch (NoSuchMethodError e) {
            return null;
        } catch (NoClassDefFoundError e) {
            return null;
        }
    }

    private static double sane(double multiplier) {
        if (Double.isNaN(multiplier) || Double.isInfinite(multiplier)
                || multiplier <= 0.0) {
            return 1.0;
        }
        return multiplier;
    }

    /** Enchant Coin-cost multiplier (shop prices). */
    static double shopPrice() {
        Difficulty d = current();
        return d == null ? 1.0 : sane(d.shopPrice);
    }

    /** Coin-reward multiplier (Scavenger). */
    static double coins() {
        Difficulty d = current();
        return d == null ? 1.0 : sane(d.coins);
    }

    /**
     * Scale a base amount via Core. Base &lt;= 0 passes through (a free
     * enchant stays free); a positive base never scales below 1.
     */
    static long scale(long base, double multiplier) {
        double mult = sane(multiplier);
        if (base <= 0 || mult == 1.0) return base;
        try {
            return Math.max(1L, Difficulty.scale(base, mult));
        } catch (NoSuchMethodError e) {
            return base;
        } catch (NoClassDefFoundError e) {
            return base;
        }
    }

    static long scaleCost(long baseCoins) {
        return scale(baseCoins, shopPrice());
    }

    static long scaleReward(long baseCoins) {
        return scale(baseCoins, coins());
    }
}
