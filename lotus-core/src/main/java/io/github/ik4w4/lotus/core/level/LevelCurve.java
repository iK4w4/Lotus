package io.github.ik4w4.lotus.core.level;

/**
 * Pure level math. No Bukkit imports: unit-testable and identical both tiers.
 *
 * XP needed to reach level l (from l-1), l = 2..max:
 *   round(xpBase + xpLinear*(l-2) + xpQuad*(l-2)^2)
 * Prize coins granted on reaching level l:
 *   round(prizeBase + prizeLinear*(l-2) + prizeQuad*(l-2)^2 + prizeCubic*(l-2)^3)
 * Shop discount percent at level l:
 *   min(discountCap, l * discountPerLevel)
 *
 * Defaults (config.yml): XP 40/18/1.2, prize 100/15/1/0.015 plus
 * milestone bonuses (10:1,000 25:5,000 50:15,000 75:30,000
 * 100:60,000 120:120,000 = 231,000), discount 0.15/level capped
 * 15 (reached at level 100). Prize values here are NORMAL-preset
 * bases; grants/display scale per level by difficulty coins
 * (super-easy x2). Exact sums asserted in CoreLogicTest:
 * cumulative XP to 120 = 796,729; lifetime prize = 1,642,293
 * normal, 3,284,586 super-easy.
 */
public final class LevelCurve {

    private final int maxLevel;
    private final double xpBase;
    private final double xpLinear;
    private final double xpQuad;
    private final double prizeBase;
    private final double prizeLinear;
    private final double prizeQuad;
    private final double prizeCubic;
    private final double discountPerLevel;
    private final double discountCap;
    private final long[] cumulativeXp; // index = level, cumulativeXp[1] = 0
    private final long lifetimePrizeCoins;
    private final java.util.Map<Integer, Long> milestoneBonus;

    /** Default milestone bonus table (normal-preset Coins). */
    public static java.util.Map<Integer, Long> defaultMilestoneBonus() {
        java.util.Map<Integer, Long> m =
                new java.util.LinkedHashMap<Integer, Long>();
        m.put(10, 1000L); m.put(25, 5000L); m.put(50, 15000L);
        m.put(75, 30000L); m.put(100, 60000L); m.put(120, 120000L);
        return m;
    }

    public LevelCurve(int maxLevel, double xpBase, double xpLinear, double xpQuad,
                      double prizeBase, double prizeLinear, double prizeQuad, double prizeCubic,
                      double discountPerLevel, double discountCap) {
        this(maxLevel, xpBase, xpLinear, xpQuad, prizeBase, prizeLinear,
                prizeQuad, prizeCubic, discountPerLevel, discountCap,
                defaultMilestoneBonus());
    }

    public LevelCurve(int maxLevel, double xpBase, double xpLinear, double xpQuad,
                      double prizeBase, double prizeLinear, double prizeQuad, double prizeCubic,
                      double discountPerLevel, double discountCap,
                      java.util.Map<Integer, Long> milestoneBonus) {
        if (maxLevel < 2) {
            throw new IllegalArgumentException("maxLevel must be >= 2");
        }
        this.maxLevel = maxLevel;
        this.xpBase = xpBase;
        this.xpLinear = xpLinear;
        this.xpQuad = xpQuad;
        this.prizeBase = prizeBase;
        this.prizeLinear = prizeLinear;
        this.prizeQuad = prizeQuad;
        this.prizeCubic = prizeCubic;
        this.discountPerLevel = discountPerLevel;
        this.discountCap = discountCap;
        this.milestoneBonus = new java.util.HashMap<Integer, Long>();
        if (milestoneBonus != null) {
            for (java.util.Map.Entry<Integer, Long> e
                    : milestoneBonus.entrySet()) {
                if (e.getKey() != null && e.getValue() != null
                        && e.getKey() >= 2 && e.getKey() <= maxLevel
                        && e.getValue() > 0L) {
                    this.milestoneBonus.put(e.getKey(), e.getValue());
                }
            }
        }
        this.cumulativeXp = new long[maxLevel + 1];
        long running = 0L;
        long prizeSum = 0L;
        for (int level = 2; level <= maxLevel; level++) {
            running += xpNeededForLevel(level);
            cumulativeXp[level] = running;
            prizeSum += prizeCoinsForLevel(level);
        }
        this.lifetimePrizeCoins = prizeSum;
    }

    public int getMaxLevel() {
        return maxLevel;
    }

    /** XP needed to go from level-1 to level. Level must be 2..maxLevel. */
    public long xpNeededForLevel(int level) {
        checkLevel(level);
        double x = level - 2;
        return Math.max(1L, Math.round(xpBase + xpLinear * x + xpQuad * x * x));
    }

    /** Total XP from level 1 start to reach the given level. */
    public long cumulativeXpForLevel(int level) {
        if (level <= 1) {
            return 0L;
        }
        checkLevel(level);
        return cumulativeXp[level];
    }

    /** Milestone bonus (normal base) at a level, 0 when none. */
    public long milestoneBonusForLevel(int level) {
        Long v = milestoneBonus.get(level);
        return v == null ? 0L : v.longValue();
    }

    /**
     * Prize coins for reaching the given level (2..maxLevel),
     * NORMAL-preset base: curve prize + milestone bonus. Grants
     * scale this per level by the difficulty coins multiplier.
     */
    public long prizeCoinsForLevel(int level) {
        checkLevel(level);
        double x = level - 2;
        return Math.max(0L, Math.round(prizeBase + prizeLinear * x
                + prizeQuad * x * x + prizeCubic * x * x * x))
                + milestoneBonusForLevel(level);
    }

    /** Prize actually granted/displayed at a coins multiplier. */
    public long scaledPrizeCoinsForLevel(int level, double coinsMult) {
        return io.github.ik4w4.lotus.core.api.Difficulty.scale(
                prizeCoinsForLevel(level), coinsMult);
    }

    /** Exact sum of prize coins for levels 2..maxLevel. */
    public long getLifetimePrizeCoins() {
        return lifetimePrizeCoins;
    }

    /** Level for a total XP amount, clamped to 1..maxLevel. */
    public int levelForXp(long totalXp) {
        if (totalXp <= 0L) {
            return 1;
        }
        int low = 1;
        int high = maxLevel;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (cumulativeXp[mid] <= totalXp) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low;
    }

    /** XP earned inside the current level (0 at level start). */
    public long xpIntoLevel(long totalXp) {
        int level = levelForXp(totalXp);
        return totalXp - cumulativeXp[level];
    }

    /** XP still needed to reach the next level, or 0 at max level. */
    public long xpToNextLevel(long totalXp) {
        int level = levelForXp(totalXp);
        if (level >= maxLevel) {
            return 0L;
        }
        return cumulativeXp[level + 1] - totalXp;
    }

    /** Shop discount percent at a level, e.g. 15.0 means 15% off. */
    public double discountPercentForLevel(int level) {
        if (level <= 1) {
            return 0.0;
        }
        return Math.min(discountCap, level * discountPerLevel);
    }

    private void checkLevel(int level) {
        if (level < 2 || level > maxLevel) {
            throw new IllegalArgumentException("level out of range: " + level);
        }
    }
}
