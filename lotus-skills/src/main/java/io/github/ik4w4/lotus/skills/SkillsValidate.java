package io.github.ik4w4.lotus.skills;

/**
 * Pure validation helpers for config values: clamp, never crash.
 * SkillsConfig logs a WARN whenever a value had to be corrected.
 */
public final class SkillsValidate {
    private SkillsValidate() { }

    public static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    public static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    /** NaN / infinite fall back to the supplied default, then clamp. */
    public static double clampDouble(double value, double min, double max, double fallback) {
        if (Double.isNaN(value) || Double.isInfinite(value)) value = fallback;
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Parse "MATERIAL:xp" -> xp, or -1 when malformed / out of range.
     * Material name itself is resolved by the caller (Bukkit).
     */
    public static long xpEntryValue(String line) {
        if (line == null) return -1;
        String[] parts = line.split(":");
        if (parts.length != 2 || parts[0].trim().isEmpty()) return -1;
        try {
            long xp = Long.parseLong(parts[1].trim());
            return (xp < 0 || xp > 1000000L) ? -1 : xp;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Parse quest "MATERIAL:amount:coins:levelXp[:keys]" ->
     * {amount, coins, levelXp, keys}, or null when malformed.
     * Amount must be >= 1 (a zero/negative amount would pay out
     * for free); rewards must be >= 0; keys (Common Crate Keys,
     * never difficulty-scaled) 0..64, absent = 0.
     */
    public static long[] questFields(String line) {
        if (line == null) return null;
        String[] parts = line.split(":");
        if ((parts.length != 4 && parts.length != 5)
                || parts[0].trim().isEmpty()) return null;
        try {
            long amount = Long.parseLong(parts[1].trim());
            long coins = Long.parseLong(parts[2].trim());
            long levelXp = Long.parseLong(parts[3].trim());
            long keys = parts.length == 5
                    ? Long.parseLong(parts[4].trim()) : 0L;
            if (amount < 1 || amount > 100000 || coins < 0 || coins > 100000000L
                    || levelXp < 0 || levelXp > 1000000L
                    || keys < 0 || keys > 64) return null;
            return new long[]{amount, coins, levelXp, keys};
        } catch (NumberFormatException e) {
            return null;
        }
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

    /** Overflow-safe multiply for job pay / prizes; saturates at cap. */
    public static long multiplyCapped(long a, long b, long cap) {
        if (a <= 0 || b <= 0) return 0;
        if (a > cap / b) return cap;
        return Math.min(cap, a * b);
    }
}
