package io.github.ik4w4.lotus.shop;

/**
 * Pure shop math, no Bukkit. Unit-tested by ShopLogicTest.
 *
 * Arbitrage rule (Lotus standard): with market boost M% on sell prices and
 * max discount D% on buy prices, every item must satisfy
 *   sell * (1+M/100) < buy * (1-D/100)
 * Defaults M=35, D=20: sell*1.35 < buy*0.80. Ratio >= 1 means a money loop.
 * The buy side is the EFFECTIVE buy price: config price (normal preset)
 * scaled by the difficulty shopPrice multiplier, before level discount.
 * Sell prices are never scaled. Scaling itself is Core Difficulty.scale;
 * the functions here take already-scaled amounts so they stay pure.
 */
public final class ShopMath {
    private ShopMath() {}

    /** Discounted total price, rounded up so discount never makes it free. */
    public static long discountedPrice(long unitPrice, int amount, double discountPercent) {
        if (unitPrice <= 0 || amount <= 0) return 0L;
        double disc = Math.max(0.0, Math.min(90.0, discountPercent));
        if (Double.isNaN(disc)) disc = 0.0;
        double total = unitPrice * (double) amount * (1.0 - disc / 100.0);
        long rounded = (long) Math.ceil(total - 1e-9);
        return Math.max(1L, rounded);
    }

    /** sell*(1+market) / (buy*(1-discount)). >= 1.0 is an arbitrage loop. */
    public static double arbitrageRatio(long sellPrice, long buyPrice,
                                        double marketPercent, double discountPercent) {
        if (buyPrice <= 0) return 0.0;
        return sellPrice * (1.0 + marketPercent / 100.0)
                / (buyPrice * (1.0 - discountPercent / 100.0));
    }

    public static boolean isLoop(long sellPrice, long buyPrice,
                                 double marketPercent, double discountPercent) {
        return arbitrageRatio(sellPrice, buyPrice, marketPercent, discountPercent) >= 1.0;
    }

    /** Next unlockable backpack size from configured tiers, or -1 at max. */
    public static int nextBackpackSlots(int current, java.util.Collection<Integer> tiers) {
        int best = -1;
        if (tiers != null) {
            for (Integer t : tiers) {
                if (t != null && t.intValue() > current
                        && (best == -1 || t.intValue() < best)) {
                    best = t.intValue();
                }
            }
        }
        return best;
    }

    /** Next backpack size after current, or -1 at max. Sizes 9/18/27/36. */
    public static int nextBackpackSlots(int current) {
        if (current < 18) return 18;
        if (current < 27) return 27;
        if (current < 36) return 36;
        return -1;
    }

    // ---------- purse cap (sell refusal, Paper = mod) ----------
    /**
     * True when the purse is at/over the balance cap (default
     * 100T = 100,000,000,000,000; maxBalance <= 0 = no cap).
     * Sell hand/sellall refuse up front with "Purse full".
     */
    public static boolean purseFull(long balance, long maxBalance) {
        return maxBalance > 0 && balance >= maxBalance;
    }

    /**
     * True when paying {@code payout} would clamp at the balance
     * cap: sell paths refuse instead of taking items for a partial
     * payout the quote never promised (no partial pay, items
     * kept). Exact fit (balance + payout == cap) is allowed;
     * payout <= 0 and maxBalance <= 0 (no cap) never refuse.
     */
    public static boolean purseCannotFit(long balance, long payout,
                                         long maxBalance) {
        if (payout <= 0 || maxBalance <= 0) return false;
        return balance >= maxBalance || payout > maxBalance - balance;
    }

    /** Mob-money cap: coins still payable inside the window. */
    public static long cappedMobPay(long alreadyPaidInWindow, long price, long cap) {
        long room = cap - alreadyPaidInWindow;
        if (room <= 0) return 0L;
        return Math.min(price, room);
    }

    // ---------- sell payout (GUI / hand / sellall share this) ----------
    /**
     * Sell payout from a fractional base total in hundredths of a coin.
     * Floor, never a 1-coin minimum: a minimum would make 1 slab (0.25)
     * pay 1 and reopen the plank->slab craft loop. Small stacks pay 0;
     * sell a bigger stack. Cap is cents per unit (conversion-aware:
     * cheapest ingredient buy cost, see SellPricing), floored to coins
     * over the whole stack so fractional caps still bind.
     */
    public static long sellPayoutCents(long baseCentsTotal, int amount,
                                       double coinsMultiplier,
                                       double coinBoostPercent,
                                       long safeCapCentsUnit) {
        if (baseCentsTotal <= 0 || amount <= 0) return 0L;
        double mult = coinsMultiplier;
        if (Double.isNaN(mult) || Double.isInfinite(mult) || mult <= 0) {
            mult = 1.0;
        }
        long gross = (long) Math.floor(baseCentsTotal * mult / 100.0);
        gross = PerkMath.boostedCoins(gross, coinBoostPercent);
        if (safeCapCentsUnit >= 0) {
            long cap = safeCapCentsUnit * (long) amount / 100L;
            if (gross > cap) gross = cap;
        }
        return gross;
    }

    /**
     * Uncapped worst-case arbitrage ratio for a sell payout scaled by
     * the difficulty coins multiplier (and optionally Coin Boost):
     * sell*coins*boost*(1+market) / (effectiveBuy*(1-maxDiscount)).
     * >= 1 means the cap in sellPayout is what stands between the
     * server and a loop. Example iron (sell 23, buy 40): normal
     * 23*1.35/32 = 0.9703125; super-easy coins x2 = 1.940625;
     * super-easy + Coin Boost V (+75%) = 3.39609375. The cap holds
     * the paid unit price at floor(40*0.80/1.35) = 23 in all three.
     */
    public static double sellAuditRatio(long sellPrice, long effectiveBuyPrice,
                                        double coinsMultiplier,
                                        double coinBoostPercent,
                                        double marketPercent,
                                        double maxDiscountPercent) {
        if (effectiveBuyPrice <= 0) return 0.0;
        double boost = 1.0 + Math.max(0.0,
                Math.min(PerkMath.MAX_BOOST_PERCENT, coinBoostPercent)) / 100.0;
        return sellPrice * coinsMultiplier * boost
                * (1.0 + marketPercent / 100.0)
                / (effectiveBuyPrice * (1.0 - maxDiscountPercent / 100.0));
    }

    /**
     * XP bottle rate text at the exact price paid on this
     * difficulty: Coins per XP, 2 decimals trimmed (750/500 =
     * "1.5", 563/500 = "1.13", 4500/6000 = "0.75").
     */
    public static String xpBottleRate(long price, long xp) {
        if (xp <= 0) return "0";
        double rate = (double) price / (double) xp;
        String s = String.format(java.util.Locale.ROOT, "%.2f", rate);
        if (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s;
    }
}
