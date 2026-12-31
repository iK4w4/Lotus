package io.github.ik4w4.lotus.shop;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;

/**
 * Difficulty multipliers from LotusCore (preset chosen in Core config).
 * Config tables in this module are the NORMAL-preset base values; every
 * gain/price point scales its base amount through here at use time, so a
 * preset change needs no config edit here.
 *
 * Fallback is exactly 1.0 (normal) when Core is absent, difficulty()
 * returns null, or the running Core is an older build without the
 * difficulty API (NoSuchMethodError / missing Difficulty class). Scaling
 * itself is Core's Difficulty.scale(long, double); the only local rule is
 * that a positive base amount never scales to 0 or below (no free items,
 * no zero rewards from rounding).
 */
final class ShopDifficulty {
    private ShopDifficulty() {}

    private static Difficulty current() {
        try {
            LotusCoreApi api = LotusCoreApi.get();
            if (api == null) return null;
            return api.difficulty();
        } catch (NoSuchMethodError e) {
            return null; // older LotusCore without difficulty()
        } catch (NoClassDefFoundError e) {
            return null; // older LotusCore without the Difficulty class
        }
    }

    private static double sane(double multiplier) {
        if (Double.isNaN(multiplier) || Double.isInfinite(multiplier)
                || multiplier <= 0.0) {
            return 1.0;
        }
        return multiplier;
    }

    /** Preset name for logs, or "normal (fallback)" when unavailable. */
    static String preset() {
        Difficulty d = current();
        if (d == null) return "normal (fallback)";
        Object preset = d.preset;
        return preset == null ? "normal (fallback)" : String.valueOf(preset);
    }

    /** Coin-income multiplier (mob money, sell payouts). */
    static double coins() {
        Difficulty d = current();
        return d == null ? 1.0 : sane(d.coins);
    }

    /** Shop buy-price multiplier (item prices, before level discount). */
    static double shopPrice() {
        Difficulty d = current();
        return d == null ? 1.0 : sane(d.shopPrice);
    }

    /**
     * Scale a base amount by a multiplier via Core. Base <= 0 is returned
     * unchanged (a configured 0 stays 0/free); a positive base floors at 1.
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
}
