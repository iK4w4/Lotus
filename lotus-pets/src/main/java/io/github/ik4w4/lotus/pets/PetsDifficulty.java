package io.github.ik4w4.lotus.pets;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;

/**
 * Difficulty multipliers from LotusCore (preset chosen in Core
 * config). Pet config prices are NORMAL-preset base values; the
 * charge scales by shopPrice at use time, like every coin cost
 * (super-easy 0.75, easy 0.9, normal 1, hard 1.25). Owned pets
 * are never re-charged or refunded on a preset change.
 * Fallback is exactly 1.0 (normal) without Core difficulty.
 */
final class PetsDifficulty {
    private PetsDifficulty() { }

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

    /** Exact difficulty-scaled pet price (base <= 0 stays free). */
    static long scaledPrice(long base) {
        if (base <= 0) return base;
        Difficulty d = current();
        double mult = d == null ? 1.0 : sane(d.shopPrice);
        if (mult == 1.0) return base;
        try {
            return Math.max(1L, Difficulty.scale(base, mult));
        } catch (NoSuchMethodError e) {
            return base;
        } catch (NoClassDefFoundError e) {
            return base;
        }
    }
}
