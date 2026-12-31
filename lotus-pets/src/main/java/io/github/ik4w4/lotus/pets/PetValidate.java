package io.github.ik4w4.lotus.pets;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure config validation helpers, no Bukkit. Every loader path clamps or
 * skips bad values and warns with key + fallback; nothing here throws on
 * bad config, so a typo can never crash enable/reload.
 */
public final class PetValidate {
    private PetValidate() {}

    /** Prices above this are treated as config typos (overflow guard). */
    public static final long MAX_PRICE = 1000000000000L;

    public static long clampLong(long value, long min, long max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    public static double clampDouble(double value, double min, double max) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return min;
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    /** A usable price: 0 = free is allowed, negative/absurd is not. */
    public static boolean validPrice(long price) {
        return price >= 0 && price <= MAX_PRICE;
    }

    /** Case-insensitive world blacklist check; null/empty list = allowed. */
    public static boolean worldBlocked(Collection<String> blacklist, String world) {
        if (blacklist == null || world == null) return false;
        for (String w : blacklist) {
            if (w != null && w.trim().equalsIgnoreCase(world)) return true;
        }
        return false;
    }

    /** Normalise a world list: trim, drop blanks/dupes (case-insensitive). */
    public static List<String> sanitizeWorlds(Collection<?> raw) {
        List<String> out = new ArrayList<String>();
        Set<String> seen = new LinkedHashSet<String>();
        if (raw != null) {
            for (Object o : raw) {
                if (o == null) continue;
                String w = String.valueOf(o).trim();
                if (w.isEmpty()) continue;
                if (seen.add(w.toLowerCase())) out.add(w);
            }
        }
        return out;
    }

    /** Parse a long defensively; returns fallback on any bad input. */
    public static long parseLong(String text, long fallback) {
        if (text == null) return fallback;
        try { return Long.parseLong(text.trim()); }
        catch (NumberFormatException e) { return fallback; }
    }
}
