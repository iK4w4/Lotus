package io.github.ik4w4.lotus.core.util;

/**
 * Pure config-validation arithmetic. No Bukkit imports: unit-testable.
 * CoreConfig logs the WARN with the key path; these helpers only decide
 * the safe value so a bad config can never crash the plugin.
 */
public final class Validate {

    private Validate() {
    }

    /** Clamp into [min, max]. Assumes min &lt;= max. */
    public static long clampLong(long value, long min, long max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    /** Clamp into [min, max]. Assumes min &lt;= max. */
    public static int clampInt(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    /** Clamp into [min, max]; NaN/infinity fall back to the default. */
    public static double clampDouble(double value, double min, double max, double fallback) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return fallback;
        }
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    public static boolean inRange(long value, long min, long max) {
        return value >= min && value <= max;
    }

    public static boolean inRange(double value, double min, double max) {
        return !Double.isNaN(value) && !Double.isInfinite(value)
                && value >= min && value <= max;
    }

    /** Non-blank trimmed string, or the fallback when null/blank. */
    public static String nonBlank(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) {
            return fallback;
        }
        return value.trim();
    }

    /**
     * A storage file name is safe only as a plain file name: no path
     * separators, no parent references, not blank. Anything else would
     * let config point the database outside the plugin folder.
     */
    public static boolean isSafeFileName(String name) {
        if (name == null) {
            return false;
        }
        String trimmed = name.trim();
        return !trimmed.isEmpty()
                && trimmed.indexOf('/') < 0
                && trimmed.indexOf('\\') < 0
                && !trimmed.equals(".")
                && !trimmed.equals("..");
    }
}
