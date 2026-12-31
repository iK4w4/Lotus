package io.github.ik4w4.lotus.chance;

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
public final class ChanceValidate {
    private ChanceValidate() {}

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

    public static int clampInt(int value, int min, int max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    /** A usable price: 0 = free is allowed, negative/absurd is not. */
    public static boolean validPrice(long price) {
        return price >= 0 && price <= MAX_PRICE;
    }

    /** A usable positive price (shop items must cost something). */
    public static boolean validPositivePrice(long price) {
        return price > 0 && price <= MAX_PRICE;
    }

    /**
     * Quantity options: keep 1..64 (max one stack), dedupe, sort ascending, cap the GUI
     * at maxSlots entries. Empty result means "use the default list".
     */
    public static List<Integer> sanitizeQuantities(Collection<?> raw, int maxSlots) {
        Set<Integer> seen = new LinkedHashSet<Integer>();
        if (raw != null) {
            for (Object o : raw) {
                if (!(o instanceof Number)) continue;
                int q = ((Number) o).intValue();
                if (q >= 1 && q <= 64) seen.add(Integer.valueOf(q));
            }
        }
        List<Integer> out = new ArrayList<Integer>(seen);
        java.util.Collections.sort(out);
        while (out.size() > Math.max(1, maxSlots)) out.remove(out.size() - 1);
        return out;
    }

    public static List<Integer> defaultQuantities() {
        List<Integer> out = new ArrayList<Integer>();
        int[] d = {1, 8, 16, 32, 64};
        for (int q : d) out.add(Integer.valueOf(q));
        return out;
    }

    /** Chance table usable when every chance > 0 and the sum is > 0. */
    public static boolean validChances(double[] chances) {
        if (chances == null || chances.length == 0) return false;
        double sum = 0;
        for (double c : chances) {
            if (Double.isNaN(c) || Double.isInfinite(c) || c <= 0) return false;
            sum += c;
        }
        return sum > 0;
    }

    /** True when the table sums to 100 within tolerance (display %). */
    public static boolean chancesSumTo100(double[] chances) {
        return Math.abs(ChanceCrateMath.chanceSum(chances) - 100.0) <= 0.001;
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

    /** Snap stored backpack slots to a real tier (9/18/27/36), never shrink
     *  below what the player may already hold: round UP to the next tier. */
    public static int snapBackpackSlots(int slots) {
        if (slots <= 9) return 9;
        if (slots <= 18) return 18;
        if (slots <= 27) return 27;
        return 36;
    }

    public static boolean validBackpackTier(int slots) {
        return slots == 9 || slots == 18 || slots == 27 || slots == 36;
    }

    /** Parse a long defensively; returns fallback on any bad input. */
    public static long parseLong(String text, long fallback) {
        if (text == null) return fallback;
        try { return Long.parseLong(text.trim()); }
        catch (NumberFormatException e) { return fallback; }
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

    public static int parseInt(String text, int fallback) {
        if (text == null) return fallback;
        try { return Integer.parseInt(text.trim()); }
        catch (NumberFormatException e) { return fallback; }
    }
}
