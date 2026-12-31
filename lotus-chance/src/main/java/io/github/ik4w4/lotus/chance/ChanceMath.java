package io.github.ik4w4.lotus.chance;

/**
 * Pure chance math for tiered crates + gambling. No Bukkit, no
 * difficulty: gambling bets/payouts are NEVER scaled by the Core
 * difficulty coins multiplier or Coin Boost (a scaled payout on an
 * unscaled bet would be a money loop), and nothing here takes a
 * multiplier input, so that rule cannot drift. Crate coin rewards
 * keep the existing difficulty scaling; callers pass already-scaled
 * coin values into the EV functions, exactly like ChanceCrateMath.crateEv.
 *
 * Exact default numbers (normal preset, asserted in ChanceLogicTest).
 * High variance by design: most plays lose or win small, rare
 * plays win huge. RTP is NOT balanced/safe: every game returns
 * about 92-97% long-run, so expected profit is always negative
 * and no loop can mint Coins.
 *   Coin Flip  true 50/50 Heads/Tails, pays x1.90 total.
 *              RTP 95%, edge 5%. Streak protection (config,
 *              default 8 losses): next losing flip refunds the
 *              smallest streak bet only (never profit, so it
 *              cannot be farmed by building a streak on small
 *              bets then betting huge); RTP 95.098% at default.
 *   Dice       pick Exactly 7 or Any Double (each 6/36 =
 *              16.667%), pays x5.70. RTP 95%, edge 5%.
 *   Slots      triples only (pairs pay 0): Cherry x3, Lemon x8,
 *              Bell x30, Lotus x300 at weights 8/6/4/2 of 20.
 *              P(any win) = 10%, P(Lotus x300) = 0.1%.
 *              RTP 94.8%, edge 5.2%.
 *   Roulette   pick 7, 13 or 21, win 1/37 = 2.703%,
 *              pays x35. RTP 94.595%, edge 5.405%.
 *   Jackpot    win 1%, 95% of every bet feeds the pool, winner
 *              takes the pool. Long-run RTP 95% + seed subsidy
 *              (at most 2% at default seed/min bet) = 95-97%.
 *   Crates     8 entries per tier, chances sum to exactly 100:
 *              80% small (below key price), 12% rare, 5% epic,
 *              2% legendary, 0.9% mythic, 0.1% jackpot entry
 *              worth about 140x the tier EV. Pity is weak/long
 *              (thresholds 30/30/25/20/15/12, rare+ guaranteed
 *              only then). Key price = ceil(1.08 x pity EV / 10)
 *              x 10, always above pity EV: key RTP about 92.6%,
 *              expected buy-open-sell profit always negative.
 *              Exchange 4 lower -> 1 higher and 1 higher -> 3
 *              lower both lose pity EV at coin x1 and x3.5
 *              (super-easy + Coin Boost V), tested.
 */
public final class ChanceMath {
    private ChanceMath() {}

    // ---------- rarity ----------
    /** Rarity rank: COMMON 0, RARE 1, EPIC 2, LEGENDARY 3, MYTHIC 4. */
    public static int rarityRank(String rarity) {
        if (rarity == null) return 0;
        String r = rarity.trim().toUpperCase();
        if (r.equals("RARE")) return 1;
        if (r.equals("EPIC")) return 2;
        if (r.equals("LEGENDARY")) return 3;
        if (r.equals("MYTHIC")) return 4;
        return 0; // COMMON and anything unknown
    }

    /** Rare-or-better: the pity guarantee threshold rarity. */
    public static boolean isRarePlus(String rarity) {
        return rarityRank(rarity) >= 1;
    }

    // ---------- crate pity ----------
    /**
     * True when this open is the pity-guaranteed one: the player has
     * already had threshold-1 consecutive non-rare opens in this
     * tier, so open number threshold is forced rare-or-better.
     * threshold <= 0 disables pity. A counter at/over threshold-1
     * (config lowered mid-streak) also guarantees the next open.
     */
    public static boolean pityGuaranteed(int nonRareStreak, int threshold) {
        return threshold > 0 && nonRareStreak >= threshold - 1;
    }

    /** Streak after an open: rare+ resets to 0, anything else +1. */
    public static int nextStreak(int nonRareStreak, boolean rarePlus) {
        return rarePlus ? 0 : Math.max(0, nonRareStreak) + 1;
    }

    /**
     * Roll index restricted to rare+ entries, renormalised by their
     * chance sum (the pity roll). r in [0,1). Returns -1 when the
     * table has no rare+ entry (pity then cannot apply).
     */
    public static int rollRarePlusIndex(double[] chances, String[] rarities,
                                        double r) {
        if (chances == null || rarities == null) return -1;
        double sum = 0.0;
        for (int i = 0; i < chances.length && i < rarities.length; i++) {
            if (isRarePlus(rarities[i]) && chances[i] > 0) sum += chances[i];
        }
        if (sum <= 0) return -1;
        double target = Math.max(0.0, Math.min(0.999999999, r)) * sum;
        double acc = 0.0;
        int last = -1;
        for (int i = 0; i < chances.length && i < rarities.length; i++) {
            if (!isRarePlus(rarities[i]) || chances[i] <= 0) continue;
            last = i;
            acc += chances[i];
            if (target < acc) return i;
        }
        return last;
    }

    /** P(rare+) of a table, normalised by the actual chance sum. */
    public static double rarePlusChance(double[] chances, String[] rarities) {
        double sum = ChanceCrateMath.chanceSum(chances);
        if (sum <= 0) return 0.0;
        double rare = 0.0;
        for (int i = 0; i < chances.length && i < rarities.length; i++) {
            if (isRarePlus(rarities[i])) rare += chances[i];
        }
        return rare / sum;
    }

    /**
     * Exact long-run EV per open with pity, by the renewal cycle:
     * a cycle ends at the first rare+ open or at the forced
     * threshold-th open, whichever comes first. With q = P(non-rare),
     * P(reaching open k+1 of a cycle) = q^k, so
     *   E[cycle length] = sum_{k=0}^{N-1} q^k
     *   E[cycle reward] = sum_{k=0}^{N-2} q^k * EV
     *                     + q^{N-1} * EV[rare+]
     *   long-run EV     = E[cycle reward] / E[cycle length]
     * threshold <= 1 or no rare+ entry returns the base EV (pity
     * every open is the caller's config choice; threshold 1 would
     * force rare+ always, handled by returning EV[rare+]).
     * Values are coin-equivalents (coins + itemValue * amount),
     * already difficulty-scaled by the caller where applicable.
     */
    public static double pityEv(double[] chances, String[] rarities,
                                double[] values, int threshold) {
        double sum = ChanceCrateMath.chanceSum(chances);
        if (sum <= 0 || values == null || values.length == 0) return 0.0;
        double ev = 0.0;
        double rareChance = 0.0;
        double rareValue = 0.0;
        for (int i = 0; i < chances.length && i < values.length; i++) {
            ev += chances[i] / sum * values[i];
            if (i < rarities.length && isRarePlus(rarities[i])) {
                rareChance += chances[i];
                rareValue += chances[i] * values[i];
            }
        }
        if (threshold <= 0 || rareChance <= 0) return ev;
        double evRare = rareValue / rareChance;
        if (threshold == 1) return evRare;
        double q = 1.0 - rareChance / sum;
        double length = 0.0;
        double reward = 0.0;
        double qk = 1.0;
        for (int k = 0; k < threshold; k++) {
            length += qk;
            if (k < threshold - 1) reward += qk * ev;
            else reward += qk * evRare;
            qk *= q;
        }
        return length > 0 ? reward / length : ev;
    }

    /**
     * Duplicate protection conversion: a duplicate item part is paid
     * as coins at exactly its EV item value (itemValue * amount,
     * unscaled sell value), so the table EV is unchanged to the
     * coin. Returns the coin amount to add instead of the item.
     */
    public static long duplicateConversionCoins(long itemValue, int amount) {
        if (itemValue <= 0 || amount <= 0) return 0L;
        return itemValue * (long) amount;
    }

    // ---------- gambling: shared ----------
    public static final String GAME_COINFLIP = "coinflip";
    public static final String GAME_DICE = "dice";
    public static final String GAME_SLOTS = "slots";
    public static final String GAME_ROULETTE = "roulette";
    public static final String GAME_JACKPOT = "jackpot";
    public static final String[] GAMES = {
            GAME_COINFLIP, GAME_DICE, GAME_SLOTS, GAME_ROULETTE,
            GAME_JACKPOT};

    public static boolean isGame(String game) {
        if (game == null) return false;
        for (String g : GAMES) if (g.equals(game)) return true;
        return false;
    }

    /**
     * Bet legality: inside [min, max] and a multiple of the game's
     * step, so every payout multiplier lands on whole coins and the
     * displayed EV% is exact for the bet actually placed.
     */
    public static boolean validBet(long bet, long min, long max, long step) {
        if (bet < min || bet > max) return false;
        return step <= 1 || bet % step == 0;
    }

    /** Total return (stake included) for a multiplier, floored. */
    public static long payoutFor(long bet, double multiplier) {
        if (bet <= 0 || multiplier <= 0) return 0L;
        return (long) Math.floor(bet * multiplier + 1e-9);
    }

    /** House edge percent from an RTP fraction: (1 - rtp) * 100. */
    public static double houseEdgePercent(double rtp) {
        return (1.0 - rtp) * 100.0;
    }

    /**
     * Daily loss limit: a bet is allowed only when even losing it
     * outright keeps today's net loss within the limit.
     * netLossToday = max(0, wagered - returned) today. limit <= 0
     * means no limit (admin choice; default config sets one).
     */
    public static boolean dailyLossAllows(long netLossToday, long bet,
                                          long limit) {
        if (limit <= 0) return true;
        return Math.max(0L, netLossToday) + bet <= limit;
    }

    /**
     * Worst-case net loss still riding on unsettled bets:
     * sum of max(0, bet - payout). The daily limit check adds this
     * to today's settled net loss, so several funded-but-unsettled
     * bets cannot each pass a limit only one of them fits in.
     */
    public static long openBetExposure(long[] bets, long[] payouts) {
        if (bets == null || payouts == null) return 0L;
        long total = 0L;
        for (int i = 0; i < bets.length && i < payouts.length; i++) {
            if (bets[i] > payouts[i]) total += bets[i] - payouts[i];
        }
        return total;
    }

    /** Daily wager limit: same worst-case shape as the loss limit. */
    public static boolean dailyWagerAllows(long wageredToday, long bet,
                                           long limit) {
        if (limit <= 0) return true;
        return Math.max(0L, wageredToday) + bet <= limit;
    }

    /** Highest payout multiplier a game can return (jackpot: pool). */
    public static double maxMultiplier(String game) {
        if (GAME_COINFLIP.equals(game)) return COINFLIP_MULTIPLIER;
        if (GAME_DICE.equals(game)) return DICE_MULTIPLIER;
        if (GAME_SLOTS.equals(game)) return SLOT_TRIPLE_MULTIPLIERS[3];
        if (GAME_ROULETTE.equals(game)) return ROULETTE_MULTIPLIER;
        return 0.0; // jackpot payout is the pool, checked directly
    }

    /**
     * Largest bet whose best possible payout fits the balance cap:
     * floor(cap / maxMultiplier). 0 = no cap. Refusing above this
     * BEFORE the roll keeps RTP exact: a winning roll is never
     * refused or clamped by the 100T cap.
     */
    public static long maxBetForCap(long cap, String game) {
        double mult = maxMultiplier(game);
        if (cap <= 0 || mult <= 0) return 0L;
        return (long) Math.floor(cap / mult);
    }

    /** Index of the wealth tier for a balance (thresholds ascending). */
    public static int wealthTierIndex(long balance, long[] thresholds) {
        int idx = 0;
        if (thresholds != null) {
            for (int i = 0; i < thresholds.length; i++) {
                if (balance >= thresholds[i]) idx = i;
            }
        }
        return idx;
    }

    /**
     * Wealth basis for today's daily limits: balance + today's
     * settled net loss + worst-case loss still riding on open bets.
     * Losing moves Coins from balance into net loss one-for-one, so
     * the basis (and therefore the limit) does not shrink under
     * usage already recorded today; earning/spending still moves
     * it. Saturates instead of overflowing.
     */
    public static long wealthBasis(long balance, long netLossToday,
                                   long openExposure) {
        long total = Math.max(0L, balance);
        long add = Math.max(0L, netLossToday);
        total = total > Long.MAX_VALUE - add
                ? Long.MAX_VALUE : total + add;
        add = Math.max(0L, openExposure);
        return total > Long.MAX_VALUE - add
                ? Long.MAX_VALUE : total + add;
    }

    /**
     * Smooth wealth-scaled max bet: wealth / 10, floored to the
     * common bet step 20 (jackpot step; every game's payout stays
     * exact). This is the wealth-tier table's own ratio at every
     * threshold (1M wealth -> 100k, 100M -> 10M, 10T -> 1T) with
     * no stale cliff between thresholds and no cap at the top row.
     */
    public static long wealthScaledMaxBet(long wealth) {
        if (wealth <= 0) return 0L;
        long raw = wealth / 10L;
        return raw / 20L * 20L;
    }

    /** Wealth-scaled daily net-loss limit: wealth / 2 (= 5x max bet). */
    public static long wealthScaledDailyLossLimit(long wealth) {
        return wealth <= 0 ? 0L : wealth / 2L;
    }

    /**
     * Wealth-scaled daily wager limit: 5 * wealth / 2 (= 25x max
     * bet, the tier table's ratio at every threshold).
     */
    public static long wealthScaledDailyWagerLimit(long wealth) {
        if (wealth <= 0) return 0L;
        if (wealth > Long.MAX_VALUE / 5L) return Long.MAX_VALUE;
        return wealth * 5L / 2L;
    }

    /**
     * Clamp a selected bet into one game's [min, max] on its step:
     * a stale 10M selection at a 1M max becomes exactly 1M (the
     * click then works), a 100 selection at jackpot's 500 min
     * becomes 500. max <= 0 means no max. A max below min returns
     * the stepped max (validBet still refuses it; config is broken).
     */
    public static long clampBet(long bet, long min, long max,
                                long step) {
        long s = Math.max(1L, step);
        long lo = Math.max(0L, min);
        long out = Math.max(lo, bet);
        if (max > 0 && out > max) out = max;
        out = out / s * s;
        if (out < lo) {
            out = lo % s == 0 ? lo : (lo / s + 1L) * s;
            if (max > 0 && out > max) out = max / s * s;
        }
        return out;
    }

    /** Smallest positive max of a set (0 when none): the bet cap
     *  every game accepts, so hub presets work in all games. */
    public static long commonMaxBet(long[] maxes) {
        long common = 0L;
        if (maxes != null) {
            for (long max : maxes) {
                if (max > 0 && (common == 0L || max < common)) {
                    common = max;
                }
            }
        }
        return common;
    }

    /**
     * Live-config migration for wealth tiers: union of the file's
     * rows with the built-in scale, per-threshold field maximum.
     * An old live config whose table stops at max-bet 1M gains the
     * current rows in memory (file untouched); a custom row above
     * the built-in scale is kept exactly. Rows are
     * {balanceAtLeast, maxBet, dailyLossLimit, dailyWagerLimit},
     * returned sorted by threshold.
     */
    public static java.util.List<long[]> mergeWealthTiers(
            java.util.List<long[]> parsed,
            java.util.List<long[]> defaults) {
        java.util.Map<Long, long[]> byThreshold =
                new java.util.TreeMap<Long, long[]>();
        mergeTierRows(byThreshold, defaults);
        mergeTierRows(byThreshold, parsed);
        return new java.util.ArrayList<long[]>(byThreshold.values());
    }

    private static void mergeTierRows(
            java.util.Map<Long, long[]> byThreshold,
            java.util.List<long[]> rows) {
        if (rows == null) return;
        for (long[] row : rows) {
            if (row == null || row.length < 4 || row[0] <= 0) continue;
            long[] cur = byThreshold.get(Long.valueOf(row[0]));
            if (cur == null) {
                byThreshold.put(Long.valueOf(row[0]),
                        new long[]{row[0], row[1], row[2], row[3]});
            } else {
                for (int i = 1; i < 4; i++) {
                    cur[i] = Math.max(cur[i], row[i]);
                }
            }
        }
    }

    /**
     * Live-config migration for bet presets: union of the file's
     * list with the built-in list, sorted. An old short list gains
     * the high presets its wealth tier may place; custom extras
     * are kept.
     */
    public static java.util.List<Long> mergePresets(
            java.util.List<Long> parsed,
            java.util.List<Long> defaults) {
        java.util.TreeSet<Long> out = new java.util.TreeSet<Long>();
        if (defaults != null) {
            for (Long v : defaults) {
                if (v != null && v.longValue() > 0) out.add(v);
            }
        }
        if (parsed != null) {
            for (Long v : parsed) {
                if (v != null && v.longValue() > 0) out.add(v);
            }
        }
        return new java.util.ArrayList<Long>(out);
    }

    /**
     * Percent-of-balance preset bet: pct% of balance, rounded DOWN
     * to the bet step (exact payouts), clamped to [min, max].
     * Returns 0 when even the minimum does not fit the balance.
     */
    public static long percentBet(long balance, double pct, long step,
                                  long min, long max) {
        if (balance < min || pct <= 0) return 0L;
        long raw = (long) Math.floor(balance * pct / 100.0);
        if (step > 1) raw = raw / step * step;
        if (raw < min) raw = min;
        if (max > 0 && raw > max) raw = max / Math.max(1L, step)
                * Math.max(1L, step);
        return raw >= min ? raw : 0L;
    }

    /** Cooldown remaining ms (0 = ready). */
    public static long cooldownLeftMs(long lastPlayMs, long nowMs,
                                      long cooldownMs) {
        if (cooldownMs <= 0 || lastPlayMs <= 0) return 0L;
        long left = lastPlayMs + cooldownMs - nowMs;
        return left > 0 ? left : 0L;
    }

    // ---------- coin flip (true 50/50) ----------
    public static final double COINFLIP_WIN_CHANCE = 0.50;
    public static final double COINFLIP_MULTIPLIER = 1.90;
    /** Bet step keeping x1.90 exact (10 * 1.90 = 19). */
    public static final long COINFLIP_STEP = 10L;

    /** r in [0,1): Heads when r < 0.50; win = result matches pick. */
    public static boolean coinflipWins(double r) {
        return r >= 0.0 && r < COINFLIP_WIN_CHANCE;
    }

    /** Base RTP without streak protection: 0.5 x 1.90 = 0.95. */
    public static double coinflipRtp() {
        return COINFLIP_WIN_CHANCE * COINFLIP_MULTIPLIER; // 0.95
    }

    /**
     * Exact long-run RTP at a constant bet with streak
     * protection. Stationary P(streak = threshold) is
     * 1 / (2^(threshold+1) - 1); half of those flips lose and
     * refund the bet, so RTP = 0.95 + 0.5 / (2^(threshold+1)-1).
     * Threshold 8: 0.950978... (95.0978%), not 95%.
     * threshold <= 0 disables protection (plain 0.95).
     */
    public static double coinflipRtp(int threshold) {
        if (threshold <= 0) return coinflipRtp();
        return coinflipRtp()
                + 0.5 / (Math.pow(2.0, threshold + 1.0) - 1.0);
    }

    /** Streak protection: refund-only after N straight losses.
     *  threshold <= 0 disables. Refund = bet back, never profit. */
    public static boolean coinflipStreakRefund(int lossStreak,
                                               int threshold,
                                               boolean wouldWin) {
        return threshold > 0 && !wouldWin
                && lossStreak >= threshold;
    }

    /**
     * Refund amount on a protected loss, capped at the smallest
     * bet that built the streak. Without the cap the streak is
     * farmable: build it at the 100 minimum, then bet the max
     * for a conditional RTP of 0.5x1.90 + 0.5x1.00 = 145%.
     * Same-bet play still refunds the whole bet.
     */
    public static long coinflipRefundAmount(long bet, int lossStreak,
                                            int threshold,
                                            boolean wouldWin,
                                            long streakMinBet) {
        if (!coinflipStreakRefund(lossStreak, threshold, wouldWin)) {
            return 0L;
        }
        long cap = streakMinBet > 0 ? streakMinBet : bet;
        return Math.max(0L, Math.min(bet, cap));
    }

    /** Exact choice legality: no silent default pick. */
    public static boolean validChoice(String game, String choice) {
        if (GAME_COINFLIP.equals(game)) {
            return "heads".equals(choice) || "tails".equals(choice);
        }
        if (GAME_DICE.equals(game)) {
            return "seven".equals(choice) || "double".equals(choice);
        }
        if (GAME_ROULETTE.equals(game)) {
            if (choice == null) return false;
            try {
                int n = Integer.parseInt(choice.trim());
                return n >= 0 && n < ROULETTE_NUMBERS;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return GAME_SLOTS.equals(game) || GAME_JACKPOT.equals(game);
    }

    // ---------- dice (exactly 7 / any double) ----------
    public static final double DICE_MULTIPLIER = 5.70;
    /** Bet step keeping x5.70 exact (10 * 5.70 = 57). */
    public static final long DICE_STEP = 10L;

    /** Exactly 7: 6 of 36 outcomes. */
    public static boolean diceSevenWins(int sum) { return sum == 7; }
    /** Any double: 6 of 36 outcomes. */
    public static boolean diceDoubleWins(int d1, int d2) {
        return d1 == d2;
    }
    /** Exact P(win) either choice: 6/36 = 16.667%. */
    public static double diceWinChance() {
        return 6.0 / 36.0;
    }
    public static double diceRtp() {
        return diceWinChance() * DICE_MULTIPLIER; // 0.95
    }

    // ---------- slots (3 reels) ----------
    /** Symbol ids 0..3: Cherry, Lemon, Bell, Lotus. */
    public static final int[] SLOT_WEIGHTS = {8, 6, 4, 2};
    public static final int SLOT_STOPS = 20;
    public static final double[] SLOT_TRIPLE_MULTIPLIERS =
            {3.0, 8.0, 30.0, 300.0};
    /** Integer multipliers: any bet is exact; step 10 by config. */
    public static final long SLOTS_STEP = 10L;

    /** Symbol for a reel stop in [0,20) by cumulative weights. */
    public static int slotSymbol(int stop) {
        int s = ((stop % SLOT_STOPS) + SLOT_STOPS) % SLOT_STOPS;
        int acc = 0;
        for (int i = 0; i < SLOT_WEIGHTS.length; i++) {
            acc += SLOT_WEIGHTS[i];
            if (s < acc) return i;
        }
        return SLOT_WEIGHTS.length - 1;
    }

    /** Payout multiplier for three symbols (0 = no win). */
    public static double slotMultiplier(int a, int b, int c) {
        if (a == b && b == c) {
            return a >= 0 && a < SLOT_TRIPLE_MULTIPLIERS.length
                    ? SLOT_TRIPLE_MULTIPLIERS[a] : 0.0;
        }
        return 0.0; // pair or nothing: no small returns
    }

    /** Exact RTP by enumerating every weighted reel outcome. */
    public static double slotsRtp() {
        double ev = 0.0;
        for (int a = 0; a < SLOT_WEIGHTS.length; a++) {
            for (int b = 0; b < SLOT_WEIGHTS.length; b++) {
                for (int c = 0; c < SLOT_WEIGHTS.length; c++) {
                    double p = (double) SLOT_WEIGHTS[a] / SLOT_STOPS
                            * SLOT_WEIGHTS[b] / SLOT_STOPS
                            * SLOT_WEIGHTS[c] / SLOT_STOPS;
                    ev += p * slotMultiplier(a, b, c);
                }
            }
        }
        return ev; // 0.948 exactly
    }

    /** P(any triple) = 0.10 with the default weights. */
    public static double slotWinChance() {
        double p = 0.0;
        for (int w : SLOT_WEIGHTS) {
            double pi = (double) w / SLOT_STOPS;
            p += pi * pi * pi;
        }
        return p;
    }

    /** P(any exact pair) = 0.60 (pays 0; shown for honesty). */
    public static double slotPairChance() {
        double p = 0.0;
        for (int i = 0; i < SLOT_WEIGHTS.length; i++) {
            double pi = (double) SLOT_WEIGHTS[i] / SLOT_STOPS;
            p += 3.0 * pi * pi * (1.0 - pi);
        }
        return p;
    }

    // ---------- roulette (one number) ----------
    public static final int ROULETTE_NUMBERS = 37;
    public static final double ROULETTE_MULTIPLIER = 35.0;
    public static final long ROULETTE_STEP = 10L;
    /** Win only when the rolled number is the picked number. */
    public static boolean rouletteWins(int rolled, int picked) {
        return rolled == picked;
    }
    public static double rouletteWinChance() {
        return 1.0 / ROULETTE_NUMBERS;
    }
    public static double rouletteRtp() {
        return rouletteWinChance() * ROULETTE_MULTIPLIER; // 0.945945...
    }

    // ---------- jackpot ----------
    public static final double JACKPOT_WIN_CHANCE = 0.01;
    /** Fraction of each jackpot bet that feeds the pool. */
    public static final double JACKPOT_POOL_FRACTION = 0.95;
    /** Bet step keeping the 95% pool contribution exact. */
    public static final long JACKPOT_STEP = 20L;

    /** Coins of a bet that enter the pool (95%, floored). */
    public static long jackpotContribution(long bet) {
        return payoutFor(bet, JACKPOT_POOL_FRACTION);
    }

    /** r in [0,1): win when r < 0.01. */
    public static boolean jackpotWins(double r) {
        return r >= 0.0 && r < JACKPOT_WIN_CHANCE;
    }

    /**
     * Live RTP of one jackpot bet at the current pool:
     * 0.01 * (pool + contribution) / bet. The winner takes the
     * whole pool including their own contribution.
     */
    public static double jackpotRtp(long pool, long bet) {
        if (bet <= 0) return 0.0;
        return JACKPOT_WIN_CHANCE
                * (Math.max(0L, pool) + jackpotContribution(bet))
                / (double) bet;
    }

    /**
     * Long-run jackpot RTP at a constant bet, seed included:
     * 95% of every bet returns through the pool, plus the seed
     * subsidy seed x 1% / bet. Bet 500, seed 1000: 97%.
     * Distinct from the live one-bet RTP above, which is tiny
     * at a fresh pool and can pass 100% at a huge pool.
     */
    public static double jackpotLongRunRtp(long seed, long bet) {
        if (bet <= 0) return 0.0;
        return JACKPOT_POOL_FRACTION
                + Math.max(0L, seed) * JACKPOT_WIN_CHANCE / (double) bet;
    }

    /**
     * Crate coin reward under a bought key's scaling snapshot:
     * difficulty and Coin Boost each capped at their buy-time
     * values, same rounding as the live path (round difficulty,
     * then floor boost). A key bought with boost toggled off
     * (or before buying the perk, or at a lower difficulty)
     * cannot appreciate when opened at higher scaling.
     * snapshotDifficulty <= 0 = earned key, live scaling applies.
     */
    public static long cappedCrateCoins(long baseCoins,
                                        double currentDifficulty,
                                        double currentBoostPercent,
                                        double snapshotDifficulty,
                                        double snapshotBoostPercent) {
        if (baseCoins <= 0) return 0L;
        double difficulty = saneFactor(currentDifficulty);
        double boost = Math.max(0.0, currentBoostPercent);
        if (snapshotDifficulty > 0) {
            difficulty = Math.min(difficulty,
                    saneFactor(snapshotDifficulty));
            boost = Math.min(boost,
                    Math.max(0.0, snapshotBoostPercent));
        }
        long scaled = Math.max(1L, Math.round(baseCoins * difficulty));
        return boostedCoins(scaled, boost);
    }

    private static double saneFactor(double factor) {
        return Double.isNaN(factor) || Double.isInfinite(factor)
                || factor <= 0 ? 1.0 : factor;
    }

    // ---------- odds disclosure (computed, never hardcoded) ----------
    /** "1 in X" denominator for a probability fraction (0.001 -> 1000). */
    public static double oneInX(double probability) {
        if (Double.isNaN(probability) || probability <= 0.0) return 0.0;
        if (probability >= 1.0) return 1.0;
        return 1.0 / probability;
    }

    /** P(value > price): the chance one open beats the key price. */
    public static double profitHitChance(double[] chances,
                                         double[] values, double price) {
        double sum = ChanceCrateMath.chanceSum(chances);
        if (sum <= 0 || values == null) return 0.0;
        double hit = 0.0;
        for (int i = 0; i < chances.length && i < values.length; i++) {
            if (values[i] > price) hit += chances[i];
        }
        return hit / sum;
    }

    /**
     * Median return: smallest value whose cumulative chance (values
     * sorted ascending) reaches 50%. Half of opens return this or
     * less. Default tiers: the 20% small entry (35+20 = 55% cum).
     */
    public static double medianValue(double[] chances, double[] values) {
        if (chances == null || values == null) return 0.0;
        int n = Math.min(chances.length, values.length);
        if (n == 0) return 0.0;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = Integer.valueOf(i);
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) {
                return Double.compare(values[a.intValue()],
                        values[b.intValue()]);
            }
        });
        double sum = ChanceCrateMath.chanceSum(chances);
        if (sum <= 0) return 0.0;
        double cum = 0.0;
        for (int i = 0; i < n; i++) {
            cum += chances[order[i].intValue()] / sum;
            if (cum >= 0.5) return values[order[i].intValue()];
        }
        return values[order[n - 1].intValue()];
    }

    /** Expected house keep over 100 opens: 100 x (price - pity EV). */
    public static double houseKeepsPer100(double price, double pityEv) {
        return 100.0 * (price - pityEv);
    }

    /** Realized RTP fraction from settled totals (0 = no plays). */
    public static double realizedRtp(long returned, long wagered) {
        return wagered > 0 ? (double) returned / (double) wagered : 0.0;
    }

    /**
     * Fraction of a daily limit used, capped at 1.0 (0 when no
     * limit set). Usage can exceed today's limit when wealth fell
     * after the bets were placed (spent/given away, config lowered);
     * the display percent must still cap at 100, with the exact
     * used/limit amounts shown beside it. Never 20004%.
     */
    public static double limitFraction(long used, long limit) {
        if (limit <= 0) return 0.0;
        return Math.min(1.0, Math.max(0L, used) / (double) limit);
    }

    /** Display percent of a daily limit used: 0..100, capped. */
    public static double limitPercent(long used, long limit) {
        return limitFraction(used, limit) * 100.0;
    }

    /** Exact headroom left under a daily limit (0 when over). */
    public static long limitRemaining(long used, long limit) {
        if (limit <= 0) return 0L;
        return Math.max(0L, limit - Math.max(0L, used));
    }

    /** Exact amount usage is over a daily limit (0 when under). */
    public static long limitOver(long used, long limit) {
        if (limit <= 0) return 0L;
        return Math.max(0L, Math.max(0L, used) - limit);
    }

    /** Limit warning fires at/above warnPercent (0 = warnings off). */
    public static boolean limitWarningDue(long used, long limit,
                                          double warnPercent) {
        return limit > 0 && warnPercent > 0.0
                && limitFraction(used, limit) * 100.0 >= warnPercent;
    }

    /** Reality check due every N plays (0 = off); bulk counts too. */
    public static boolean realityCheckDue(long playsThisSession,
                                          int everyPlays) {
        return everyPlays > 0 && playsThisSession > 0
                && playsThisSession % everyPlays == 0;
    }

    /** True when plays crossed a reality-check multiple (bulk-safe). */
    public static boolean realityCheckCrossed(long playsBefore,
                                              long playsAfter,
                                              int everyPlays) {
        return everyPlays > 0 && playsAfter > playsBefore
                && playsAfter / everyPlays > playsBefore / everyPlays;
    }

    /** Celebration is honest only on a real profit. */
    public static boolean isProfit(double value, double cost) {
        return value > cost;
    }

    /**
     * Weighted spin-frame index: animation frames sample the same
     * normalised distribution as the real roll, so a 0.1% jackpot
     * icon appears in about 0.1% of frames, never 1-in-8.
     */
    public static int weightedSpinIndex(double[] chances, double r) {
        return ChanceCrateMath.rollIndexNormalized(chances, r);
    }

    /** Exact P(win) of a gamble game (slots: any triple). */
    public static double winChance(String game) {
        if (GAME_COINFLIP.equals(game)) return COINFLIP_WIN_CHANCE;
        if (GAME_DICE.equals(game)) return diceWinChance();
        if (GAME_SLOTS.equals(game)) return slotWinChance();
        if (GAME_ROULETTE.equals(game)) return rouletteWinChance();
        if (GAME_JACKPOT.equals(game)) return JACKPOT_WIN_CHANCE;
        return 0.0;
    }

    /** P(Lotus triple x300) = (2/20)^3 = 0.1% at default weights. */
    public static double slotJackpotChance() {
        double p = (double) SLOT_WEIGHTS[SLOT_WEIGHTS.length - 1]
                / SLOT_STOPS;
        return p * p * p;
    }

    // ---------- journal state machine ----------
    // PREPARED: journal row written, bet not yet confirmed deducted.
    //   Recovery voids it (no payout, no refund): paying it could
    //   duplicate coins if the crash hit before the deduction.
    // FUNDED: bet deducted, outcome + payout fixed in the row.
    //   Recovery/disconnect settles it exactly once.
    // SETTLED / VOID: terminal, never paid again. The store claims
    //   FUNDED -> SETTLED with a conditional UPDATE, so two settle
    //   paths (animation end + quit + join recovery) pay once.
    public static final String JOURNAL_PREPARED = "PREPARED";
    public static final String JOURNAL_FUNDED = "FUNDED";
    public static final String JOURNAL_SETTLED = "SETTLED";
    public static final String JOURNAL_VOID = "VOID";

    public static boolean journalCanSettle(String status) {
        return JOURNAL_FUNDED.equals(status);
    }

    public static boolean journalCanVoid(String status) {
        return JOURNAL_PREPARED.equals(status);
    }

    public static boolean journalTerminal(String status) {
        return JOURNAL_SETTLED.equals(status) || JOURNAL_VOID.equals(status);
    }

    /** Coin Boost (LotusShop perk, read optionally): floor bonus, cap +75%. */
    public static long boostedCoins(long base, double percent) {
        if (base <= 0) return 0L;
        double pct = Math.max(0.0, Math.min(75.0, percent));
        if (Double.isNaN(pct)) pct = 0.0;
        return base + (long) Math.floor(base * pct / 100.0);
    }
}
