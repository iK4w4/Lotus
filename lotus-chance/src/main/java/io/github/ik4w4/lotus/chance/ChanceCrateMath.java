package io.github.ik4w4.lotus.chance;

/**
 * Pure crate math, no Bukkit: reward names, EV, chance percents
 * and rolls. (Shop/sell math lives in LotusShop ShopMath; this
 * class previously carried a dead copy of it.)
 */
public final class ChanceCrateMath {
    private ChanceCrateMath() {}

    /**
     * Crate reward display name with the scaled coin amount, comma
     * grouped ("1,300 Coins"). Default names embed the base coins
     * ("650 Coins", "1000 Coins + 2 Diamonds"): the standalone base
     * number is swapped for the comma-formatted scaled one, also when
     * scaled == base, so "1000 Coins" reads "1,000 Coins" on the
     * normal preset too. A custom name without that number gets the
     * scaled coins appended, so the GUI and the win message never
     * promise the unscaled amount.
     */
    public static String scaledRewardName(String name, long baseCoins,
                                          long scaledCoins) {
        String text = name == null ? "" : name;
        String formatted = io.github.ik4w4.lotus.core.economy.CoinMath
                .format(scaledCoins);
        if (baseCoins <= 0) return text;
        // Default names embed the comma-grouped base ("1,820
        // Coins"), so match that form first, then the plain form.
        String baseFormatted = io.github.ik4w4.lotus.core.economy
                .CoinMath.format(baseCoins);
        String swapped = text.replaceFirst(
                java.util.regex.Pattern.quote(baseFormatted),
                java.util.regex.Matcher.quoteReplacement(formatted));
        if (swapped.equals(text)) {
            swapped = text.replaceFirst(
                    "\\b" + baseCoins + "\\b",
                    java.util.regex.Matcher.quoteReplacement(
                            formatted));
        }
        if (!swapped.equals(text)) return swapped;
        if (scaledCoins == baseCoins) return text;
        return text.isEmpty() ? formatted + " Coins"
                : text + " (+" + formatted + " Coins)";
    }

    /**
     * Expected value of one crate roll, coin-equivalent:
     *   EV = sum_i (chance_i / sum(chances))
     *        * (coins_i + itemValue_i * amount_i)
     * Normalised by the actual chance sum, matching
     * rollIndexNormalized, so a table that does not sum to 100 still
     * shows the exact EV of the roll that happens. Common table
     * (sum 100): normal EV 1,496.25 (coin part 1,179.965, item
     * part 316.285); coins x2 (super-easy) EV 2,676.215.
     * Callers pass difficulty-scaled (and Coin-Boosted) coin rewards;
     * item values stay at sell price (sell prices are not scaled).
     */
    public static double crateEv(double[] chances, long[] coins, long[] itemValues, int[] amounts) {
        double sum = chanceSum(chances);
        if (sum <= 0) return 0.0;
        double ev = 0.0;
        for (int i = 0; i < chances.length; i++) {
            ev += chances[i] / sum * (coins[i] + itemValues[i] * amounts[i]);
        }
        return ev;
    }

    /** Displayed win chance percent, normalised like the roll. */
    public static double chancePercent(double chance, double chanceSum) {
        return chanceSum > 0 ? chance / chanceSum * 100.0 : 0.0;
    }

    /**
     * Comma-grouped decimal with up to 3 fraction digits, trailing
     * zeros trimmed: 2467.275 -&gt; "2,467.275", 47 -&gt; "47",
     * 0.5 -&gt; "0.5". Used for crate EV and chance percents so no
     * crate number ever shows ungrouped. Rounds half-up at 3 digits;
     * the default table values are exact at 3 digits.
     */
    public static String formatDecimal(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        long scaled = Math.round(value * 1000.0);
        boolean negative = scaled < 0;
        long abs = Math.abs(scaled);
        String whole = io.github.ik4w4.lotus.core.economy.CoinMath
                .format(abs / 1000L);
        long frac = abs % 1000L;
        StringBuilder out = new StringBuilder();
        if (negative) out.append('-');
        out.append(whole);
        if (frac > 0) {
            String digits = String.valueOf(frac + 1000L).substring(1);
            int end = digits.length();
            while (end > 0 && digits.charAt(end - 1) == '0') end--;
            out.append('.').append(digits.substring(0, end));
        }
        return out.toString();
    }

    /**
     * "1 in X" text for a probability fraction: 0.001 -> "1 in
     * 1,000", 0.35 -> "1 in 2.9", 1/6 -> "1 in 6". One decimal
     * under 10 (so 35% never reads as a false "1 in 3"), whole
     * numbers at/above 10, comma-grouped.
     */
    public static String formatOneInX(double probability) {
        double x = ChanceMath.oneInX(probability);
        if (x <= 0) return "never";
        if (x < 10.0) {
            double rounded = Math.round(x * 10.0) / 10.0;
            return "1 in " + formatDecimal(rounded);
        }
        return "1 in " + io.github.ik4w4.lotus.core.economy.CoinMath
                .format(Math.round(x));
    }

    /** Signed Coins with explicit + on profit: "+1,250" / "-375". */
    public static String formatSigned(long value) {
        String body = io.github.ik4w4.lotus.core.economy.CoinMath
                .format(value);
        return value > 0 ? "+" + body : body;
    }

    /** EV display: rounded whole Coins, comma grouped (no decimals). */
    public static String formatEv(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "0";
        return io.github.ik4w4.lotus.core.economy.CoinMath
                .format(Math.round(value));
    }

    /**
     * Key price above EV: ceil(multiplier x pity EV / 10) x 10,
     * at least the config floor. Default multiplier 1.08 gives
     * key RTP about 92.6% (price near EV, never below it):
     * multiplier >= 1.05 (config clamp) keeps price > pity EV,
     * so expected buy-open-sell profit is always negative.
     */
    public static long keyPrice(double pityEv, double multiplier,
                                long floor) {
        long auto = (long) Math.ceil(
                Math.max(0.0, pityEv) * Math.max(1.05, multiplier)
                        / 10.0) * 10L;
        return Math.max(Math.max(100L, floor), auto);
    }

    public static double chanceSum(double[] chances) {
        double sum = 0.0;
        for (double c : chances) sum += c;
        return sum;
    }

    /** Roll index for r in [0,100). Last entry absorbs rounding. */
    public static int rollIndex(double[] chances, double r) {
        if (chances == null || chances.length == 0) return -1;
        double acc = 0.0;
        for (int i = 0; i < chances.length; i++) {
            acc += chances[i];
            if (r < acc) return i;
        }
        return chances.length - 1;
    }

    /**
     * Roll index for r in [0,1), normalised by the actual chance sum, so a
     * table that does not sum to 100 still rolls proportionally instead of
     * dumping the remainder on the last entry.
     */
    public static int rollIndexNormalized(double[] chances, double r) {
        if (chances == null || chances.length == 0) return -1;
        double sum = chanceSum(chances);
        if (sum <= 0) return -1;
        double target = Math.max(0.0, Math.min(0.999999999, r)) * sum;
        return rollIndex(chances, target);
    }

}
