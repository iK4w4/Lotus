package io.github.ik4w4.lotus.enchants;

/**
 * Pure validation helpers for config values: clamp, never crash.
 * EnchantsConfig logs a WARN whenever a value had to be corrected.
 * Same shape as the other modules' *Validate classes.
 */
public final class EnchantsValidate {
    private EnchantsValidate() { }

    public static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    /** NaN / infinite fall back to the supplied default, then clamp. */
    public static double clampDouble(double value, double min, double max,
                                     double fallback) {
        if (Double.isNaN(value) || Double.isInfinite(value)) value = fallback;
        return Math.max(min, Math.min(max, value));
    }

    /** Parse a whole number in [min, max]; -1 when malformed/outside. */
    public static long parseBounded(String text, long min, long max) {
        if (text == null) return -1;
        try {
            long v = Long.parseLong(text.trim());
            return (v < min || v > max) ? -1 : v;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
