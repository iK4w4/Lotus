package io.github.ik4w4.lotus.skills;

import java.util.Set;

/**
 * Pure math for admin set/add prizes:
 *   /lotus skills admin set &lt;player&gt; &lt;skill&gt; &lt;level&gt; [noprizes]
 *   /lotus skills admin add &lt;player&gt; &lt;skill&gt; &lt;xp&gt; [noprizes]
 * Prizes grant BY DEFAULT, same as a natural level-up: every
 * level above the already-claimed level up to the new level pays
 * exactly once. The optional trailing "noprizes" skips granting.
 * Claimed advances to the new level before anything is granted,
 * so a repeat set/add to the same level grants 0, never double.
 * Coins scale by the difficulty coins
 * multiplier and Level XP by the levelXp multiplier, per level
 * (same rounding as a normal level-up prize), then summed.
 * Crate Keys never scale. No Bukkit: unit-tested.
 */
public final class PrizeMath {
    private PrizeMath() { }

    /**
     * Parse the optional trailing flag of an admin set/add.
     * args are the tokens after "admin" (set/add, player, skill,
     * amount[, flag]). Prizes grant by default: Boolean.TRUE when
     * the flag is absent (or a redundant "prizes"), Boolean.FALSE
     * for a trailing "noprizes", null for any other shape.
     */
    public static Boolean parseGrantPrizes(String[] args) {
        if (args == null) return null;
        if (args.length == 4) return Boolean.TRUE;
        if (args.length == 5 && "noprizes".equalsIgnoreCase(args[4])) {
            return Boolean.FALSE;
        }
        if (args.length == 5 && "prizes".equalsIgnoreCase(args[4])) {
            return Boolean.TRUE;
        }
        return null;
    }

    /** First level that would pay: above claimed, never below 2. */
    public static int firstPrizeLevel(int claimed, int newLevel) {
        return Math.max(2, claimed + 1);
    }

    /** Levels that would pay going from claimed to newLevel. */
    public static int prizeLevelCount(int claimed, int newLevel) {
        return Math.max(0, newLevel - firstPrizeLevel(claimed, newLevel) + 1);
    }

    /**
     * Totals for the paying levels claimed+1..newLevel:
     * [coins, levelXp, crateKeys, levelCount]. Each level's coins
     * and Level XP are difficulty-scaled individually (the same
     * DifficultyScale.scale a normal level-up uses), so the total
     * matches granting the levels one by one. Empty range (set
     * down, same level, already claimed) totals all zero.
     */
    public static long[] totals(SkillCurve curve, int claimed, int newLevel,
                                Set<Integer> keyLevels,
                                double coinsMultiplier,
                                double levelXpMultiplier) {
        java.util.Map<Integer, Integer> counts =
                new java.util.HashMap<Integer, Integer>();
        if (keyLevels != null) {
            for (Integer l : keyLevels) counts.put(l, 1);
        }
        return totals(curve, claimed, newLevel, counts, null,
                coinsMultiplier, levelXpMultiplier);
    }

    /**
     * Totals with escalating key counts and milestone items:
     * [coins, levelXp, crateKeys, levelCount, milestoneItems].
     * keyCounts / itemCounts map level -> count granted at that
     * level (null = none). Keys/items never difficulty-scale.
     */
    public static long[] totals(SkillCurve curve, int claimed, int newLevel,
                                java.util.Map<Integer, Integer> keyCounts,
                                java.util.Map<Integer, Integer> itemCounts,
                                double coinsMultiplier,
                                double levelXpMultiplier) {
        long coins = 0, levelXp = 0, keys = 0, items = 0;
        int first = firstPrizeLevel(claimed, newLevel);
        for (int level = first; level <= newLevel; level++) {
            coins += DifficultyScale.scale(curve.prizeCoins(level),
                    coinsMultiplier);
            levelXp += DifficultyScale.scale(
                    curve.levelXpReward(level), levelXpMultiplier);
            if (keyCounts != null && keyCounts.containsKey(level)) {
                keys += Math.max(0, keyCounts.get(level));
            }
            if (itemCounts != null && itemCounts.containsKey(level)) {
                items += Math.max(0, itemCounts.get(level));
            }
        }
        return new long[]{coins, levelXp, keys,
                Math.max(0, newLevel - first + 1), items};
    }

    /**
     * One level's prize [coins, levelXp, key?1:0], difficulty
     * scaled per level - the exact table the summary lines show
     * and the totals sum.
     */
    public static long[] levelPrize(SkillCurve curve, int level,
                                    Set<Integer> keyLevels,
                                    double coinsMultiplier,
                                    double levelXpMultiplier) {
        return new long[]{
                DifficultyScale.scale(curve.prizeCoins(level), coinsMultiplier),
                DifficultyScale.scale(curve.levelXpReward(level),
                        levelXpMultiplier),
                keyLevels != null && keyLevels.contains(level) ? 1 : 0};
    }

    /**
     * Decade-aligned ranges for a grouped summary of many levels:
     * 11..60 -&gt; [11,20],[21,30],[31,40],[41,50],[51,60];
     * 7..25 -&gt; [7,10],[11,20],[21,25]. Empty when last &lt; first.
     */
    public static int[][] groupRanges(int first, int last) {
        if (last < first) return new int[0][];
        java.util.List<int[]> out = new java.util.ArrayList<int[]>();
        int start = first;
        while (start <= last) {
            int end = Math.min(last, ((start - 1) / 10 + 1) * 10);
            out.add(new int[]{start, end});
            start = end + 1;
        }
        return out.toArray(new int[out.size()][]);
    }
}
